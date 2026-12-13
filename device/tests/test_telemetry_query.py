"""Тесты агрегации истории для API: интервалы, средние, энергия и стоимость."""

from datetime import datetime, timedelta, timezone

import pytest

from lighting.domain import EnergyRecord, Measurement, Room
from lighting.telemetry.query import energy_report, sensor_history


def at(hour: int, minute: int = 0, second: int = 0, day: int = 30) -> datetime:
    return datetime(2026, 11, day, hour, minute, second).astimezone()


class StubDatabase:
    """Заглушка storage: отдаёт подготовленные строки и запоминает, что у неё спросили."""

    def __init__(self, measurements=(), energy=(), rooms=()) -> None:
        self._measurements = list(measurements)
        self._energy = list(energy)
        self._rooms = list(rooms)
        self.calls: list[tuple] = []

    def load_measurements(self, sensor_id: int, since: datetime, until: datetime):
        self.calls.append(("measurements", sensor_id, since, until))
        return self._measurements

    def load_energy(self, since: datetime, until: datetime, room_id: int | None = None):
        self.calls.append(("energy", since, until, room_id))
        return self._energy

    def load_rooms(self):
        return self._rooms


def measurement(moment: datetime, lux: float, cct: int | None, sensor_id: int = 1) -> Measurement:
    return Measurement(time=moment, sensor_id=sensor_id, room_id=1, lux=lux, cct=cct)


def record(moment: datetime, room_id: int | None, energy_wh: float, lamp_id: int = 1) -> EnergyRecord:
    return EnergyRecord(time=moment, lamp_id=lamp_id, room_id=room_id, energy_wh=energy_wh)


# ---------- История замеров ----------


def test_minute_bucket_averages_lux_and_cct() -> None:
    database = StubDatabase(
        measurements=[
            measurement(at(10, 0, 15), lux=100.0, cct=3000),
            measurement(at(10, 0, 45), lux=200.0, cct=5000),
            measurement(at(10, 1, 10), lux=300.0, cct=None),
        ]
    )

    points = sensor_history(database, sensor_id=1, since=at(10), until=at(11), bucket="minute")

    assert [(point.ts, point.lux, point.cct) for point in points] == [
        (at(10, 0), 150.0, 4000),
        (at(10, 1), 300.0, None),
    ]


def test_hour_bucket_groups_the_whole_hour() -> None:
    database = StubDatabase(
        measurements=[measurement(at(10, 0, 15), 100.0, 3000), measurement(at(10, 40), 200.0, 5000)]
    )

    points = sensor_history(database, sensor_id=1, since=at(10), until=at(11), bucket="hour")

    assert len(points) == 1
    assert (points[0].ts, points[0].lux, points[0].cct) == (at(10), 150.0, 4000)


def test_empty_period_returns_no_points() -> None:
    assert sensor_history(StubDatabase(), sensor_id=1, since=at(10), until=at(11), bucket="hour") == []


def test_unknown_reading_bucket_is_rejected() -> None:
    with pytest.raises(ValueError):
        sensor_history(StubDatabase(), sensor_id=1, since=at(10), until=at(11), bucket="day")


def test_period_and_sensor_are_passed_to_storage() -> None:
    database = StubDatabase()

    sensor_history(database, sensor_id=2, since=at(10), until=at(11), bucket="minute")

    assert database.calls == [("measurements", 2, at(10), at(11))]


# ---------- Энергия ----------


def test_energy_points_totals_and_cost() -> None:
    database = StubDatabase(
        energy=[
            record(at(10, 5), room_id=1, energy_wh=100.0),
            record(at(10, 45), room_id=2, energy_wh=50.0),
            record(at(11, 10), room_id=1, energy_wh=30.0),
        ],
        rooms=[Room(id=1, name="Гостиная"), Room(id=2, name="Кухня")],
    )

    report = energy_report(database, tariff_rub_per_kwh=6.0, since=at(10), until=at(12), bucket="hour")

    assert [(point.ts, point.energy_wh, point.cost_rub) for point in report.points] == [
        (at(10), 150.0, 0.9),
        (at(11), 30.0, 0.18),
    ]
    assert report.total_kwh == 0.18
    assert report.total_cost_rub == 1.08


def test_energy_by_room_uses_room_names() -> None:
    database = StubDatabase(
        energy=[record(at(10, 5), room_id=1, energy_wh=100.0), record(at(10, 6), room_id=2, energy_wh=50.0)],
        rooms=[Room(id=1, name="Гостиная"), Room(id=2, name="Кухня")],
    )

    report = energy_report(database, tariff_rub_per_kwh=6.0, since=at(10), until=at(11), bucket="hour")

    assert [(item.room_id, item.name, item.energy_wh) for item in report.by_room] == [
        (1, "Гостиная", 100.0),
        (2, "Кухня", 50.0),
    ]


def test_deleted_room_gets_fallback_name() -> None:
    database = StubDatabase(energy=[record(at(10, 5), room_id=7, energy_wh=10.0)], rooms=[])

    report = energy_report(database, tariff_rub_per_kwh=6.0, since=at(10), until=at(11), bucket="hour")

    assert report.by_room[0].name == "Комната удалена"


def test_energy_day_bucket_and_room_filter() -> None:
    database = StubDatabase(
        energy=[record(at(10, 5), room_id=1, energy_wh=100.0), record(at(23, 59), room_id=1, energy_wh=20.0)],
        rooms=[Room(id=1, name="Гостиная")],
    )

    report = energy_report(
        database, tariff_rub_per_kwh=6.0, since=at(0), until=at(23, 59, 59), bucket="day", room_id=1
    )

    assert len(report.points) == 1
    assert report.points[0].ts == at(0)
    assert report.points[0].energy_wh == 120.0
    assert database.calls[-1] == ("energy", at(0), at(23, 59, 59), 1)


def test_unknown_energy_bucket_is_rejected() -> None:
    with pytest.raises(ValueError):
        energy_report(StubDatabase(), 6.0, at(10), at(11), bucket="minute")


# ---------- Часовой пояс ----------


DEVICE_TZ = timezone(timedelta(hours=5))


def test_energy_is_grouped_in_device_timezone() -> None:
    """В базе время в UTC: 18:00Z — это ещё 30 ноября, а 20:30Z — уже 1 декабря в +05:00."""
    database = StubDatabase(
        energy=[
            record(datetime(2026, 11, 30, 18, 0, tzinfo=timezone.utc), room_id=1, energy_wh=60.0),
            record(datetime(2026, 11, 30, 20, 30, tzinfo=timezone.utc), room_id=1, energy_wh=60.0),
        ],
        rooms=[Room(id=1, name="Гостиная")],
    )

    report = energy_report(
        database,
        6.0,
        since=datetime(2026, 11, 30, 0, 0, tzinfo=DEVICE_TZ),
        until=datetime(2026, 12, 2, 0, 0, tzinfo=DEVICE_TZ),
        bucket="day",
    )

    assert [point.ts for point in report.points] == [
        datetime(2026, 11, 30, 0, 0, tzinfo=DEVICE_TZ),
        datetime(2026, 12, 1, 0, 0, tzinfo=DEVICE_TZ),
    ]


def test_readings_are_grouped_in_device_timezone() -> None:
    database = StubDatabase(measurements=[measurement(datetime(2026, 11, 30, 19, 10, tzinfo=timezone.utc), 100.0, 3000)])

    points = sensor_history(
        database,
        sensor_id=1,
        since=datetime(2026, 11, 30, 0, 0, tzinfo=DEVICE_TZ),
        until=datetime(2026, 12, 2, 0, 0, tzinfo=DEVICE_TZ),
        bucket="hour",
    )

    assert points[0].ts == datetime(2026, 12, 1, 0, 0, tzinfo=DEVICE_TZ)


def test_period_without_timezone_is_rejected() -> None:
    with pytest.raises(ValueError):
        sensor_history(StubDatabase(), 1, datetime(2026, 11, 30, 10), datetime(2026, 11, 30, 11), "hour")
