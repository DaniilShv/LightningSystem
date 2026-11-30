import asyncio
import logging
import sqlite3
import time
from datetime import datetime, timedelta
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from lighting.hal import Clock
from lighting.runtime.config import Settings
from lighting.runtime.main import circadian_loop, create_app, output_loop

KEY = {"X-API-Key": "secret"}


def make_settings(tmp_path: Path, runtime: str = "virtual", fade_ms: float = 600) -> Settings:
    return Settings(_env_file=None, runtime=runtime, api_key="secret", db_path=tmp_path / "test.db", fade_ms=fade_ms)


def test_output_loop_fades_lamps_in_running_app(tmp_path: Path) -> None:
    with TestClient(create_app(make_settings(tmp_path)), headers=KEY) as client:
        room_id = client.post("/api/v1/rooms", json={"name": "Гостиная"}).json()["id"]
        client.put(f"/api/v1/rooms/{room_id}/lamps/1")
        client.post(f"/api/v1/rooms/{room_id}/power", json={"on": True})

        # Цикл вывода работает в фоне: даём ему время, а не вызываем вручную.
        deadline = time.monotonic() + 3
        lamp = client.get("/api/v1/lamps").json()[0]
        while lamp["brightness"] < 100 and time.monotonic() < deadline:
            time.sleep(0.05)
            lamp = client.get("/api/v1/lamps").json()[0]

    assert lamp["brightness"] == 100
    assert lamp["power_w"] == 24


def test_lamps_are_turned_off_on_shutdown(tmp_path: Path) -> None:
    app = create_app(make_settings(tmp_path))
    with TestClient(app, headers=KEY) as client:
        room_id = client.post("/api/v1/rooms", json={"name": "Гостиная"}).json()["id"]
        client.put(f"/api/v1/rooms/{room_id}/lamps/1")
        client.post(f"/api/v1/rooms/{room_id}/power", json={"on": True})
        time.sleep(1)
        service = app.state.lighting_service

    assert all(light.duty == 0 for light in service._lights.values())


def test_hardware_runtime_starts_without_i2c(tmp_path: Path, caplog: pytest.LogCaptureFixture) -> None:
    """В hardware лампы — GpioLight (в тестах ножки виртуальные, conftest). На ПК нет шины I2C:
    датчики не создаются, но устройство работает, а причина видна в логе."""
    app = create_app(make_settings(tmp_path, "hardware"))
    with caplog.at_level(logging.ERROR), TestClient(app, headers=KEY) as client:
        assert client.get("/api/v1/health").json()["runtime"] == "hardware"
        assert len(client.get("/api/v1/lamps").json()) == 8
        assert app.state.sensor_drivers == {}

    assert sum("не подключён" in record.message for record in caplog.records) == 3


def test_virtual_sensors_see_only_their_lamps(tmp_path: Path) -> None:
    app = create_app(make_settings(tmp_path, fade_ms=0))
    # Ночь: уличного света нет, поэтому датчик видит только лампы.
    app.state.clock.set_time(datetime(2026, 11, 23, 23, 0).astimezone())
    with TestClient(app, headers=KEY) as client:
        room_id = client.post("/api/v1/rooms", json={"name": "Кухня"}).json()["id"]
        # Лампу «Люстра» из гостиной привязываем к кухне: физически она осталась в гостиной.
        client.put(f"/api/v1/rooms/{room_id}/lamps/1")
        client.post(f"/api/v1/rooms/{room_id}/power", json={"on": True})
        # Ждём больше шага цикла опроса: за один полный замер инерция датчика успевает дойти до света лампы.
        time.sleep(1.3)

        sensors = app.state.sensor_drivers
        living, kitchen = sensors[1].read().lux, sensors[2].read().lux

    assert len(sensors) == 3
    assert living == pytest.approx(400, rel=0.03)
    assert kitchen == 0


def test_auto_mode_works_through_api(tmp_path: Path) -> None:
    """Вся цепочка: цикл опроса датчиков → service → регулятор → цикл вывода → лампы → датчик."""
    app = create_app(make_settings(tmp_path, fade_ms=0))
    # Ночь: уличного света нет, освещённость даёт только лампа.
    app.state.clock.set_time(datetime(2026, 11, 23, 23, 0).astimezone())
    with TestClient(app, headers=KEY) as client:
        room_id = client.post("/api/v1/rooms", json={"name": "Гостиная", "target_lux": 300}).json()["id"]
        for lamp_id in (1, 2, 3):
            client.put(f"/api/v1/rooms/{room_id}/lamps/{lamp_id}")
        client.put(f"/api/v1/rooms/{room_id}/sensor/1")

        # Датчик читает цикл опроса, вручную его не трогаем: ждём статус «онлайн».
        deadline = time.monotonic() + 3
        room = client.get(f"/api/v1/rooms/{room_id}").json()
        while room["sensor"]["status"] != "online" and time.monotonic() < deadline:
            time.sleep(0.05)
            room = client.get(f"/api/v1/rooms/{room_id}").json()
        assert room["sensor"]["status"] == "online"

        # 40 % дают около 80 lux при цели 300: регулятору есть куда поднимать уставку.
        response = client.patch(f"/api/v1/rooms/{room_id}/control", json={"brightness": 40, "mode": "auto"})
        assert response.status_code == 200

        # Дальше всё делает фоновый цикл: ждём, пока lux подойдёт к цели.
        deadline = time.monotonic() + 10
        room = client.get(f"/api/v1/rooms/{room_id}").json()
        while abs(room["sensor"]["lux"] - 300) > 30 and time.monotonic() < deadline:
            time.sleep(0.1)
            room = client.get(f"/api/v1/rooms/{room_id}").json()

    assert room["mode"] == "auto"
    assert room["sensor"]["status"] == "online"
    assert 0 < room["brightness"] < 100
    assert abs(room["sensor"]["lux"] - 300) <= 30


def test_sensor_readings_are_stored_in_history(tmp_path: Path) -> None:
    """Цикл опроса пишет каждый замер в SQLite: после остановки записи на месте."""
    app = create_app(make_settings(tmp_path, fade_ms=0))
    app.state.clock.set_time(datetime(2026, 11, 23, 23, 0).astimezone())
    with TestClient(app, headers=KEY) as client:
        assert client.get("/api/v1/health").status_code == 200
        time.sleep(2.5)  # первый замер сразу, второй через секунду

    with sqlite3.connect(tmp_path / "test.db") as connection:
        count, sensor_ids = connection.execute("SELECT COUNT(*), COUNT(DISTINCT sensor_id) FROM measurements").fetchone()

    assert count >= 2
    assert sensor_ids == 3


class BrokenService:
    def __init__(self) -> None:
        self.calls = 0

    def tick(self, dt: float) -> None:
        self.calls += 1
        raise RuntimeError("сбой")


class StepClock(Clock):
    """Часы, которые идут на 30 мс за каждое обращение."""

    def __init__(self) -> None:
        self.moment = datetime(2026, 11, 23, 20, 0).astimezone()

    def now(self) -> datetime:
        self.moment += timedelta(milliseconds=30)
        return self.moment


async def _run_circadian_briefly(service, clock, period_s: float = 0.01) -> None:
    """Прокрутить циркадный цикл пару раз, не дожидаясь минуты."""
    task = asyncio.create_task(circadian_loop(service, clock, period_s=period_s))
    await asyncio.sleep(0.05)
    task.cancel()


class BrokenCircadianService:
    def __init__(self) -> None:
        self.calls = 0

    def get_site(self):
        self.calls += 1
        raise RuntimeError("сбой")


def test_circadian_loop_sets_shade_from_the_curve(tmp_path: Path) -> None:
    """В 13:00 кривая объекта даёт 6000 K; комнату в ручном режиме не трогаем."""
    app = create_app(make_settings(tmp_path, fade_ms=0))
    app.state.clock.set_time(datetime(2026, 11, 23, 13, 0).astimezone())
    with TestClient(app, headers=KEY) as client:
        circadian_room = client.post("/api/v1/rooms", json={"name": "Гостиная"}).json()["id"]
        manual_room = client.post("/api/v1/rooms", json={"name": "Кухня"}).json()["id"]
        client.patch(f"/api/v1/rooms/{circadian_room}/control", json={"color_mode": "circadian"})
        client.patch(f"/api/v1/rooms/{manual_room}/control", json={"color_temp_k": 2700})

        asyncio.run(_run_circadian_briefly(app.state.lighting_service, app.state.clock))

        assert client.get(f"/api/v1/rooms/{circadian_room}").json()["color_temp_k"] == 6000
        assert client.get(f"/api/v1/rooms/{manual_room}").json()["color_temp_k"] == 2700


def test_circadian_loop_survives_errors() -> None:
    service = BrokenCircadianService()

    asyncio.run(_run_circadian_briefly(service, StepClock()))

    assert service.calls > 1


def test_output_loop_survives_errors() -> None:
    service = BrokenService()

    async def run_briefly() -> None:
        task = asyncio.create_task(output_loop(service, StepClock()))
        await asyncio.sleep(0.2)
        task.cancel()

    asyncio.run(run_briefly())

    assert service.calls > 1
