"""Тесты учёта энергии: арифметика Вт·ч и фоновый цикл."""

import asyncio
import logging
from datetime import datetime, timedelta

import pytest

from lighting.domain import EnergyRecord, Lamp, LampPins
from lighting.hal import Clock, PowerMeter
from lighting.telemetry.energy import energy_loop, energy_records


class StubDatabase:
    def __init__(self, lamps=(), fail: bool = False) -> None:
        self.energy: list[EnergyRecord] = []
        self._lamps = list(lamps)
        self._fail = fail

    def load_lamps(self):
        return self._lamps

    def add_energy(self, records) -> None:
        if self._fail:
            raise RuntimeError("база недоступна")
        self.energy.extend(records)


class StubPowerMeter(PowerMeter):
    def __init__(self, power: dict[int, float]) -> None:
        self._power = power

    def power_by_lamp_w(self) -> dict[int, float]:
        return dict(self._power)


class StepClock(Clock):
    """Каждое обращение сдвигает время вперёд: цикл видит настоящий интервал."""

    def __init__(self, step_seconds: float) -> None:
        self.moment = datetime(2026, 11, 30, 23, 0).astimezone()
        self._step = timedelta(seconds=step_seconds)

    def now(self) -> datetime:
        current = self.moment
        self.moment += self._step
        return current


def lamp(lamp_id: int, room_id: int | None) -> Lamp:
    return Lamp(
        id=lamp_id,
        name=f"Лампа {lamp_id}",
        pins=LampPins(relay=5, warm=17, cool=27),
        max_power_w=24,
        room_id=room_id,
    )


# ---------- Арифметика ----------


def test_energy_is_power_times_seconds() -> None:
    moment = datetime(2026, 11, 30, 23, 0).astimezone()

    records = energy_records([lamp(1, 1), lamp(2, 1)], {1: 10.0, 2: 24.0}, seconds=10, moment=moment)

    assert [(item.lamp_id, item.room_id) for item in records] == [(1, 1), (2, 1)]
    assert records[0].energy_wh == pytest.approx(10 * 10 / 3600)
    assert records[1].energy_wh == pytest.approx(24 * 10 / 3600)
    assert all(item.time == moment for item in records)


def test_off_lamps_are_skipped() -> None:
    moment = datetime(2026, 11, 30, 23, 0).astimezone()

    records = energy_records([lamp(1, 1), lamp(2, None)], {1: 0.0, 2: 5.0}, seconds=60, moment=moment)

    assert len(records) == 1
    assert (records[0].lamp_id, records[0].room_id) == (2, None)
    assert records[0].energy_wh == pytest.approx(5 * 60 / 3600)


def test_zero_interval_is_rejected() -> None:
    with pytest.raises(ValueError):
        energy_records([], {}, seconds=0, moment=datetime.now().astimezone())


# ---------- Цикл ----------


def test_loop_writes_energy_with_room_on_the_moment() -> None:
    database = StubDatabase(lamps=[lamp(1, room_id=2), lamp(2, room_id=None)])

    async def run_briefly() -> None:
        task = asyncio.create_task(
            energy_loop(database, StubPowerMeter({1: 10.0, 2: 5.0}), StepClock(step_seconds=10), period_s=0.01)
        )
        await asyncio.sleep(0.05)
        task.cancel()

    asyncio.run(run_briefly())

    assert len(database.energy) >= 2
    rooms = {(item.lamp_id, item.room_id) for item in database.energy}
    assert rooms == {(1, 2), (2, None)}
    assert all(item.energy_wh > 0 for item in database.energy)


def test_loop_survives_storage_error(caplog: pytest.LogCaptureFixture) -> None:
    database = StubDatabase(lamps=[lamp(1, 1)], fail=True)

    async def run_briefly() -> None:
        task = asyncio.create_task(
            energy_loop(database, StubPowerMeter({1: 10.0}), StepClock(step_seconds=10), period_s=0.01)
        )
        await asyncio.sleep(0.05)
        task.cancel()

    with caplog.at_level(logging.ERROR):
        asyncio.run(run_briefly())

    assert any("Ошибка учёта энергии" in record.message for record in caplog.records)
