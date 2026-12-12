"""Учёт энергии: раз в несколько секунд складываем Вт·ч по каждой лампе (docs/model.md).

Мощность берётся у `PowerMeter`: в `virtual` она считается из ШИМ, в `hardware`
её может дать датчик тока. Время — только из `Clock`, поэтому ускоренные часы
ускоряют и накопление энергии.
"""

import asyncio
import logging
from collections.abc import Sequence
from datetime import datetime

from lighting.domain import EnergyRecord, Lamp
from lighting.domain.rules import energy_record
from lighting.hal import Clock, PowerMeter
from lighting.storage import Database

ENERGY_PERIOD_S = 10.0

log = logging.getLogger(__name__)


def energy_records(
    lamps: Sequence[Lamp],
    power_by_lamp_w: dict[int, float],
    seconds: float,
    moment: datetime,
) -> list[EnergyRecord]:
    """Энергия каждой горящей лампы за интервал `seconds` по правилу `energy_record`.

    Лампы с нулевой мощностью не пишем: строки без энергии только засоряют историю.
    """
    if seconds <= 0:
        raise ValueError(f"Интервал учёта энергии должен быть больше нуля, получено {seconds}")

    records: list[EnergyRecord] = []
    for lamp in lamps:
        power_w = power_by_lamp_w.get(lamp.id, 0.0)
        if power_w <= 0:
            continue
        records.append(energy_record(lamp, power_w, seconds, moment))
    return records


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
            records = energy_records(database.load_lamps(), power_meter.power_by_lamp_w(), seconds, moment)
            if records:
                database.add_energy(records)
        except Exception:
            # Цикл не должен падать: ошибка в лог, работа продолжается.
            log.exception("Ошибка учёта энергии")
