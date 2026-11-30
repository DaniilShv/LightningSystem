"""Роуты симуляции: подключаются только при `RUNTIME=virtual` (docs/api.md).

Здесь ручки виртуального железа: уличный свет, обрыв провода датчика и часы.
Состояние меняют драйверы `sim`, роуты только проверяют запрос и зовут их методы.
"""

from datetime import datetime

from fastapi import APIRouter, Depends, HTTPException, Request, status
from pydantic import BaseModel, Field

from lighting.api.deps import require_api_key
from lighting.api.dto import ErrorOut
from lighting.sim import VirtualClock, VirtualSensor

router = APIRouter(
    prefix="/api/v1/sim",
    tags=["Симуляция"],
    dependencies=[Depends(require_api_key)],
    responses={401: {"model": ErrorOut, "description": "Нет API-ключа или ключ неверный"}},
)


class DaylightIn(BaseModel):
    lux: float | None = Field(
        default=None, ge=0, description="Уличный свет в lux; null — вернуть суточную кривую"
    )


class DaylightOut(BaseModel):
    daylight_lux: float | None


class FaultIn(BaseModel):
    fault: bool = Field(description="true — оборвать провод датчика, false — починить")


class FaultOut(BaseModel):
    sensor_id: int
    fault: bool


class ClockIn(BaseModel):
    time: str | None = Field(default=None, description="Время суток ЧЧ:ММ, например 19:30")
    speed: float | None = Field(default=None, gt=0, description="Ускорение времени, например 60")
    reset: bool = Field(default=False, description="Вернуть реальное время и скорость ×1")


class ClockOut(BaseModel):
    time: datetime
    speed: float


@router.post("/daylight", summary="Задать уличный свет (только симуляция)")
def set_daylight(body: DaylightIn, request: Request) -> DaylightOut:
    """Число задаёт уличный свет всем датчикам, `null` возвращает суточную кривую."""
    for driver in request.app.state.sensor_drivers.values():
        if isinstance(driver, VirtualSensor):
            driver.set_daylight(body.lux)
    return DaylightOut(daylight_lux=body.lux)


@router.post(
    "/sensors/{sensor_id}/fault",
    summary="Оборвать или починить провод датчика (только симуляция)",
    responses={404: {"model": ErrorOut, "description": "Нет такого датчика"}},
)
def set_sensor_fault(sensor_id: int, body: FaultIn, request: Request) -> FaultOut:
    """Имитирует обрыв провода: после трёх ошибок подряд датчик уходит в оффлайн."""
    driver = request.app.state.sensor_drivers.get(sensor_id)
    if driver is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, detail=f"Датчика {sensor_id} нет")
    if not isinstance(driver, VirtualSensor):
        raise HTTPException(
            status.HTTP_409_CONFLICT, detail="Обрыв провода можно имитировать только у виртуального датчика"
        )
    if body.fault:
        driver.break_wire()
    else:
        driver.repair()
    return FaultOut(sensor_id=sensor_id, fault=body.fault)


@router.post("/clock", summary="Перемотать или ускорить время (только симуляция)")
def set_clock(body: ClockIn, request: Request) -> ClockOut:
    """`time` перематывает на время суток, `speed` ускоряет, `reset` возвращает реальное время."""
    clock = request.app.state.clock
    if not isinstance(clock, VirtualClock):
        raise HTTPException(status.HTTP_409_CONFLICT, detail="Время можно менять только у виртуальных часов")
    if body.reset:
        clock.reset()
    if body.time is not None:
        clock.set_time(_time_of_day(clock.now(), body.time))
    if body.speed is not None:
        clock.set_speed(body.speed)
    return ClockOut(time=clock.now(), speed=clock.speed)


def _time_of_day(now: datetime, text: str) -> datetime:
    """Собрать момент на тех же сутках по строке ЧЧ:ММ в поясе устройства."""
    parts = text.split(":")
    if len(parts) != 2 or not all(part.isdigit() for part in parts):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, detail="Время должно быть в формате ЧЧ:ММ")
    hours, minutes = (int(part) for part in parts)
    if not (0 <= hours < 24 and 0 <= minutes < 60):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_CONTENT, detail="Время должно быть в пределах суток")
    return now.replace(hour=hours, minute=minutes, second=0, microsecond=0)
