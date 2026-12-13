"""Тесты цикла опроса датчиков: замер уходит в service, ошибки не останавливают цикл."""

import asyncio
import logging

import pytest

from lighting.hal import SensorDriver, SensorError, SensorReading
from lighting.telemetry.sensors import read_sensors_once, sensor_loop


class RecordingService:
    """Заглушка service: запоминает, что ей передал цикл."""

    def __init__(self) -> None:
        self.readings: list[tuple[int, float, int | None]] = []
        self.failures: list[int] = []

    def record_sensor_reading(self, sensor_id: int, lux: float, cct: int | None) -> None:
        self.readings.append((sensor_id, lux, cct))

    def record_sensor_failure(self, sensor_id: int) -> None:
        self.failures.append(sensor_id)


class FakeSensor(SensorDriver):
    """Датчик, который отдаёт заданное показание или бросает заданную ошибку."""

    def __init__(self, reading: SensorReading | None = None, error: Exception | None = None) -> None:
        self._reading = reading
        self._error = error
        self.reads = 0

    def read(self) -> SensorReading:
        self.reads += 1
        if self._error is not None:
            raise self._error
        assert self._reading is not None
        return self._reading


def test_reading_is_passed_to_service() -> None:
    service = RecordingService()
    driver = FakeSensor(SensorReading(lux=296.4, cct=3720))

    asyncio.run(read_sensors_once(service, {1: driver}))

    assert service.readings == [(1, 296.4, 3720)]
    assert service.failures == []


def test_sensor_error_is_reported_as_failure() -> None:
    service = RecordingService()
    driver = FakeSensor(error=SensorError("обрыв провода"))

    asyncio.run(read_sensors_once(service, {1: driver}))

    assert service.failures == [1]
    assert service.readings == []


def test_unexpected_error_does_not_stop_other_sensors(caplog: pytest.LogCaptureFixture) -> None:
    """Сбой одного датчика не должен мешать читать соседние."""
    service = RecordingService()
    drivers = {
        1: FakeSensor(error=RuntimeError("сбой драйвера")),
        2: FakeSensor(SensorReading(lux=10.0, cct=None)),
    }

    with caplog.at_level(logging.ERROR):
        asyncio.run(read_sensors_once(service, drivers))

    assert service.readings == [(2, 10.0, None)]
    assert service.failures == []
    assert any("Неожиданная ошибка чтения датчика 1" in record.message for record in caplog.records)


def test_loop_reads_more_than_once() -> None:
    service = RecordingService()
    driver = FakeSensor(SensorReading(lux=1.0, cct=3000))

    async def run_briefly() -> None:
        task = asyncio.create_task(sensor_loop(service, {1: driver}, period_s=0.01))
        await asyncio.sleep(0.05)
        task.cancel()

    asyncio.run(run_briefly())

    assert driver.reads > 1


def test_loop_survives_service_error() -> None:
    """Ошибка в service не должна убивать цикл: следующий замер всё равно пройдёт."""

    class FlakyService(RecordingService):
        def record_sensor_reading(self, sensor_id: int, lux: float, cct: int | None) -> None:
            super().record_sensor_reading(sensor_id, lux, cct)
            raise RuntimeError("сбой базы")

    service = FlakyService()
    driver = FakeSensor(SensorReading(lux=1.0, cct=3000))

    async def run_briefly() -> None:
        task = asyncio.create_task(sensor_loop(service, {1: driver}, period_s=0.01))
        await asyncio.sleep(0.05)
        task.cancel()

    asyncio.run(run_briefly())

    assert driver.reads > 1
