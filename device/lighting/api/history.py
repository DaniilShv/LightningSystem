"""История замеров и энергия за период (docs/api.md, раздел «История и энергия»)."""

from datetime import datetime
from typing import Annotated, Literal

from fastapi import APIRouter, Query

from lighting.api.deps import NOT_FOUND, Service
from lighting.api.dto import EnergyOut, ReadingsOut

router = APIRouter()

# Время без пояса и from >= to отклоняет service (ValueError → 422), неверный bucket — сам FastAPI.
INVALID_PERIOD = {422: {"description": "Неверный период или интервал: нет часового пояса, from >= to, bucket не из списка"}}

Since = Annotated[datetime, Query(alias="from", description="Начало периода, ISO 8601 с часовым поясом")]
Until = Annotated[datetime, Query(alias="to", description="Конец периода (не включая), ISO 8601 с часовым поясом")]


@router.get(
    "/sensors/{sensor_id}/readings",
    summary="История замеров датчика: средние lux и CCT по интервалам",
    tags=["Датчики"],
    responses=NOT_FOUND | INVALID_PERIOD,
)
def sensor_readings(
    sensor_id: int, since: Since, until: Until, bucket: Literal["minute", "hour"], service: Service
) -> ReadingsOut:
    return ReadingsOut.from_points(bucket, service.sensor_history(sensor_id, since, until, bucket))


@router.get(
    "/energy",
    summary="Энергия и стоимость за период — для графика",
    tags=["Энергия"],
    responses=NOT_FOUND | INVALID_PERIOD,
)
def energy(
    since: Since, until: Until, bucket: Literal["hour", "day"], service: Service, room_id: int | None = None
) -> EnergyOut:
    return EnergyOut.from_report(bucket, service.energy_report(since, until, bucket, room_id))
