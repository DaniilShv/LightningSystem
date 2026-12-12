"""Тесты роутов симуляции: уличный свет, обрыв провода, часы."""

from datetime import datetime, timedelta
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from lighting.hal import SensorError
from lighting.runtime.config import Settings
from lighting.runtime.main import create_app

KEY = {"X-API-Key": "secret"}
MIDDAY = datetime(2026, 11, 23, 12, 0).astimezone()


def make_app(tmp_path: Path, runtime: str = "virtual"):
    settings = Settings(
        _env_file=None, runtime=runtime, api_key="secret", db_path=tmp_path / "test.db", fade_ms=0
    )
    return create_app(settings)


def test_daylight_overrides_the_curve_and_can_be_reset(tmp_path: Path) -> None:
    app = make_app(tmp_path)
    app.state.clock.set_time(MIDDAY)
    with TestClient(app, headers=KEY) as client:
        app.state.clock.set_time(MIDDAY + timedelta(seconds=5))
        assert app.state.sensor_drivers[1].read().lux > 800  # полдень, окно 1.0

        response = client.post("/api/v1/sim/daylight", json={"lux": 0})
        assert response.status_code == 200
        assert response.json() == {"daylight_lux": 0.0}

        app.state.clock.set_time(MIDDAY + timedelta(seconds=10))
        assert app.state.sensor_drivers[1].read().lux == 0

        client.post("/api/v1/sim/daylight", json={"lux": None})
        app.state.clock.set_time(MIDDAY + timedelta(seconds=15))
        assert app.state.sensor_drivers[1].read().lux > 800


def test_negative_daylight_is_rejected(tmp_path: Path) -> None:
    with TestClient(make_app(tmp_path), headers=KEY) as client:
        assert client.post("/api/v1/sim/daylight", json={"lux": -10}).status_code == 422


def test_fault_breaks_and_repairs_the_sensor(tmp_path: Path) -> None:
    app = make_app(tmp_path)
    with TestClient(app, headers=KEY) as client:
        response = client.post("/api/v1/sim/sensors/1/fault", json={"fault": True})

        assert response.json() == {"sensor_id": 1, "fault": True}
        with pytest.raises(SensorError):
            app.state.sensor_drivers[1].read()

        client.post("/api/v1/sim/sensors/1/fault", json={"fault": False})
        assert app.state.sensor_drivers[1].read().lux is not None


def test_fault_of_unknown_sensor_is_404(tmp_path: Path) -> None:
    with TestClient(make_app(tmp_path), headers=KEY) as client:
        assert client.post("/api/v1/sim/sensors/99/fault", json={"fault": True}).status_code == 404


def test_clock_moves_time_and_speed(tmp_path: Path) -> None:
    app = make_app(tmp_path)
    with TestClient(app, headers=KEY) as client:
        body = client.post("/api/v1/sim/clock", json={"time": "19:30", "speed": 600}).json()

        moment = datetime.fromisoformat(body["time"])
        assert (moment.hour, moment.minute) == (19, 30)
        assert body["speed"] == 600
        assert app.state.clock.speed == 600

        reset = client.post("/api/v1/sim/clock", json={"reset": True}).json()
        assert reset["speed"] == 1


def test_bad_time_is_422(tmp_path: Path) -> None:
    with TestClient(make_app(tmp_path), headers=KEY) as client:
        assert client.post("/api/v1/sim/clock", json={"time": "25:00"}).status_code == 422
        assert client.post("/api/v1/sim/clock", json={"time": "вечер"}).status_code == 422


def test_sim_routes_need_the_api_key(tmp_path: Path) -> None:
    with TestClient(make_app(tmp_path)) as client:
        assert client.post("/api/v1/sim/daylight", json={"lux": 0}).status_code == 401


def test_sim_routes_do_not_exist_in_hardware(tmp_path: Path) -> None:
    with TestClient(make_app(tmp_path, runtime="hardware"), headers=KEY) as client:
        assert client.post("/api/v1/sim/daylight", json={"lux": 0}).status_code == 404
