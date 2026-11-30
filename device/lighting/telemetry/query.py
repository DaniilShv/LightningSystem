"""Агрегация истории для API: средние показания за интервал, энергия по комнатам и суммарно.

Здесь только арифметика над строками из `storage`: сами таблицы и выборку делает
`Database` (docs/api.md, раздел «История и энергия»).
"""

from collections.abc import Sequence
from dataclasses import dataclass
from datetime import datetime

from lighting.domain import EnergyRecord, Measurement

READING_BUCKETS = ("minute", "hour")
ENERGY_BUCKETS = ("hour", "day")
DELETED_ROOM_NAME = "Комната удалена"


@dataclass(frozen=True)
class ReadingPoint:
    """Средние показания датчика за интервал."""

    ts: datetime
    lux: float
    cct: int | None


@dataclass(frozen=True)
class EnergyPoint:
    """Энергия и её стоимость за интервал."""

    ts: datetime
    energy_wh: float
    cost_rub: float


@dataclass(frozen=True)
class RoomEnergy:
    """Сколько энергии израсходовала комната за весь период."""

    room_id: int
    name: str
    energy_wh: float


@dataclass(frozen=True)
class EnergyReport:
    """Ответ `GET /energy`: точки для графика и итоги."""

    points: list[EnergyPoint]
    total_kwh: float
    total_cost_rub: float
    by_room: list[RoomEnergy]


def sensor_history(
    database, sensor_id: int, since: datetime, until: datetime, bucket: str
) -> list[ReadingPoint]:
    """История замеров датчика, усреднённая по интервалам minute | hour."""
    if bucket not in READING_BUCKETS:
        raise ValueError(f"Интервал истории должен быть одним из {READING_BUCKETS}, получено {bucket}")

    groups: dict[datetime, list[Measurement]] = {}
    for measurement in database.load_measurements(sensor_id, since, until):
        groups.setdefault(_bucket_start(measurement.time, bucket), []).append(measurement)

    return [
        ReadingPoint(ts=ts, lux=round(_mean_lux(items), 1), cct=_mean_cct(items))
        for ts, items in sorted(groups.items())
    ]


def energy_report(
    database,
    tariff_rub_per_kwh: float,
    since: datetime,
    until: datetime,
    bucket: str,
    room_id: int | None = None,
) -> EnergyReport:
    """Энергия за период по интервалам hour | day, с итогами и разбивкой по комнатам."""
    if bucket not in ENERGY_BUCKETS:
        raise ValueError(f"Интервал энергии должен быть одним из {ENERGY_BUCKETS}, получено {bucket}")

    records = database.load_energy(since, until, room_id)
    per_bucket: dict[datetime, float] = {}
    per_room: dict[int, float] = {}
    for record in records:
        ts = _bucket_start(record.time, bucket)
        per_bucket[ts] = per_bucket.get(ts, 0.0) + record.energy_wh
        if record.room_id is not None:
            per_room[record.room_id] = per_room.get(record.room_id, 0.0) + record.energy_wh

    names = {room.id: room.name for room in database.load_rooms()}
    points = [
        EnergyPoint(ts=ts, energy_wh=round(wh, 1), cost_rub=round(_cost(wh, tariff_rub_per_kwh), 2))
        for ts, wh in sorted(per_bucket.items())
    ]
    by_room = [
        RoomEnergy(room_id=room, name=names.get(room, DELETED_ROOM_NAME), energy_wh=round(wh, 1))
        for room, wh in sorted(per_room.items())
    ]
    total_wh = sum(per_bucket.values())

    return EnergyReport(
        points=points,
        total_kwh=round(total_wh / 1000, 3),
        total_cost_rub=round(_cost(total_wh, tariff_rub_per_kwh), 2),
        by_room=by_room,
    )


def _bucket_start(moment: datetime, bucket: str) -> datetime:
    """Начало интервала: минута, час или сутки — по часам устройства."""
    if bucket == "minute":
        return moment.replace(second=0, microsecond=0)
    if bucket == "hour":
        return moment.replace(minute=0, second=0, microsecond=0)
    if bucket == "day":
        return moment.replace(hour=0, minute=0, second=0, microsecond=0)
    raise ValueError(f"Неизвестный интервал: {bucket}")


def _mean_lux(measurements: Sequence[Measurement]) -> float:
    return sum(item.lux for item in measurements) / len(measurements)


def _mean_cct(measurements: Sequence[Measurement]) -> int | None:
    """Средний оттенок только по тем замерам, где он определён (lux >= 1)."""
    values = [item.cct for item in measurements if item.cct is not None]
    if not values:
        return None
    return round(sum(values) / len(values))


def _cost(energy_wh: float, tariff_rub_per_kwh: float) -> float:
    return energy_wh / 1000 * tariff_rub_per_kwh
