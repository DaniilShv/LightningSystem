"""Цикл опроса датчиков: раз в секунду читает драйверы и передаёт замеры в service.

Своей логики у цикла нет: он только читает датчики и вызывает методы
`LightingService` (docs/architecture.md, «Цикл работы»; AGENTS.md, «Стыки между зонами»).
Статус онлайн/оффлайн, переход комнаты в `manual` при потере датчика и шаг
авто-регулятора считает `service`, а историю замеров пишет `SensorHistory`.
"""

import asyncio
import logging
from typing import TYPE_CHECKING

from lighting.hal import SensorDriver, SensorError
from lighting.telemetry.history import SensorHistory

if TYPE_CHECKING:
    # Только для подсказок типов: telemetry не зависит от service во время работы.
    from lighting.service.lighting import LightingService

# Шаг опроса из docs/architecture.md: датчик имеет инерцию около секунды,
# а авто-регулятор рассчитан на один замер в секунду.
SENSOR_PERIOD_S = 1.0

log = logging.getLogger(__name__)


async def read_sensors_once(
    service: "LightingService",
    drivers: dict[int, SensorDriver],
    history: SensorHistory | None = None,
) -> None:
    """Прочитать все датчики по одному разу, отдать результат в service и в историю."""
    for sensor_id, driver in drivers.items():
        try:
            # Настоящий TCS34725 отвечает за ~100 мс и блокирует поток, поэтому чтение
            # уходит в отдельный поток и не тормозит HTTP и цикл вывода ламп.
            reading = await asyncio.to_thread(driver.read)
        except SensorError:
            service.record_sensor_failure(sensor_id)
        except Exception:
            # Неожиданный сбой одного датчика не должен останавливать цикл и остальные датчики.
            log.exception("Неожиданная ошибка чтения датчика %s", sensor_id)
        else:
            sensor = service.record_sensor_reading(sensor_id, reading.lux, reading.cct)
            if history is not None:
                try:
                    history.add(sensor, reading.lux, reading.cct)
                except Exception:
                    # История — не повод терять остальные датчики в этом проходе.
                    log.exception("Не удалось записать замер датчика %s в историю", sensor_id)


async def sensor_loop(
    service: "LightingService",
    drivers: dict[int, SensorDriver],
    history: SensorHistory | None = None,
    period_s: float = SENSOR_PERIOD_S,
) -> None:
    """Опрашивать датчики, пока работает устройство: первый замер сразу, дальше раз в period_s."""
    while True:
        try:
            await read_sensors_once(service, drivers, history)
        except Exception:
            # Цикл не должен падать: ошибка в лог, работа продолжается.
            log.exception("Ошибка в цикле опроса датчиков")
        await asyncio.sleep(period_s)
