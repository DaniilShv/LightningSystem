"""Тесты записи истории замеров: что именно уходит в storage."""

from datetime import datetime

from lighting.domain import Sensor, SensorConnection
from lighting.hal import Clock
from lighting.telemetry.history import SensorHistory


class StubDatabase:
    def __init__(self) -> None:
        self.measurements = []

    def add_measurement(self, measurement) -> None:
        self.measurements.append(measurement)


class FixedClock(Clock):
    def __init__(self, moment: datetime) -> None:
        self.moment = moment

    def now(self) -> datetime:
        return self.moment


def sensor(room_id: int | None) -> Sensor:
    return Sensor(
        id=2,
        name="Кухня",
        connection=SensorConnection(bus="I2C-1", address=0x29, mux_channel=1),
        room_id=room_id,
    )


def test_measurement_is_stored_with_clock_time_and_room() -> None:
    database = StubDatabase()
    moment = datetime(2026, 11, 30, 22, 15).astimezone()

    SensorHistory(database, FixedClock(moment)).add(sensor(room_id=3), lux=296.4, cct=3720)

    assert len(database.measurements) == 1
    saved = database.measurements[0]
    assert (saved.time, saved.sensor_id, saved.room_id, saved.lux, saved.cct) == (
        moment,
        2,
        3,
        296.4,
        3720,
    )


def test_unbound_sensor_is_stored_without_room() -> None:
    database = StubDatabase()

    SensorHistory(database, FixedClock(datetime(2026, 11, 30, 22, 15).astimezone())).add(
        sensor(room_id=None), lux=0.0, cct=None
    )

    assert database.measurements[0].room_id is None
    assert database.measurements[0].cct is None
