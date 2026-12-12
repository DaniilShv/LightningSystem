"""Запись истории замеров в storage.

История — не состояние устройства: уставки и лампы меняет `service`, а замеры
пишет `telemetry` (docs/architecture.md).
"""

from lighting.domain import Measurement, Sensor
from lighting.hal import Clock
from lighting.storage import Database


class SensorHistory:
    """Пишет каждый успешный замер датчика в таблицу измерений."""

    def __init__(self, database: Database, clock: Clock) -> None:
        self._database = database
        self._clock = clock

    def add(self, sensor: Sensor, lux: float, cct: int | None) -> None:
        """Сохранить замер с текущим временем устройства и комнатой датчика (инвариант 12)."""
        self._database.add_measurement(
            Measurement(
                time=self._clock.now(),
                sensor_id=sensor.id,
                room_id=sensor.room_id,
                lux=lux,
                cct=cct,
            )
        )
