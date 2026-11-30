"""Учёт энергии: раз в несколько секунд складываем Вт·ч по каждой лампе (docs/model.md).

Мощность берётся у `PowerMeter`: в `virtual` она считается из ШИМ, в `hardware`
её может дать датчик тока. Время — только из `Clock`, поэтому ускоренные часы
ускоряют и накопление энергии.
"""

import asyncio
import logging
from datetime import datetime

from lighting.domain import EnergyRecord
from lighting.hal import Clock, PowerMeter
from lighting.storage import Database

ENERGY_PERIOD_S = 10.0

log = logging.getLogger(__name__)


def energy_records(
    power_by_lamp_w: dict[int, float],
    room_by_lamp: dict[int, int | None],
    seconds: float,
    moment: datetime,
) -> list[EnergyRecord]:
    """Энергия каждой горящей лампы за интервал: Вт·ч = Вт · с / 3600.

    Лампы с нулевой мощностью не пишем: строки без энергии только засоряют историю.
    """
    if seconds <= 0:
        raise ValueError(f"Интервал учёта энергии должен быть больше нуля, получено {seconds}")

    return [
        EnergyRecord(
            time=moment,
            lamp_id=lamp_id,
            room_id=room_by_lamp.get(lamp_id),
            energy_wh=round(power_w * seconds / 3600, 4),
        )
        for lamp_id, power_w in sorted(power_by_lamp_w.items())
        if power_w > 0
    ]


async def energy_loop(
    database: Database,
    power_meter: PowerMeter,
    clock: Clock,
    period_s: float = ENERGY_PERIOD_S,
) -> None:
    """Раз в period_s записывать накопленную энергию по лампам."""
    previous = clock.now()
    while True:
        await asyncio.sleep(period_s)
        moment = clock.now()
        seconds = (moment - previous).total_seconds()
        previous = moment
        if seconds <= 0:
            # Часы перемотали назад — интервал не накопился.
            continue
        try:
            records = energy_records(power_meter.power_by_lamp_w(), _room_by_lamp(database), seconds, moment)
            if records:
                database.add_energy(records)
        except Exception:
            # Цикл не должен падать: ошибка в лог, работа продолжается.
            log.exception("Ошибка учёта энергии")


def _room_by_lamp(database: Database) -> dict[int, int | None]:
    """Комната каждой лампы на момент замера (инвариант 12): снимок при записи, не при чтении."""
    return {lamp.id: lamp.room_id for lamp in database.load_lamps()}
