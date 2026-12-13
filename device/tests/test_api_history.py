"""API истории и энергии: формы ответов из docs/api.md, интервалы, фильтр по комнате, ошибки.

Историю кладём прямо в базу устройства за октябрь: фоновые циклы пишут «сейчас» и этот период не трогают.
"""

from collections.abc import Iterator
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest
from fastapi.testclient import TestClient

from lighting.domain import EnergyRecord, Measurement
from lighting.runtime.config import Settings
from lighting.runtime.main import create_app
from lighting.storage import Database

KEY = {"X-API-Key": "secret"}
UTC = timezone.utc


def at(day: int, hour: int, minute: int = 0) -> datetime:
    return datetime(2026, 10, day, hour, minute, tzinfo=UTC)


def period(since: datetime, until: datetime, bucket: str) -> dict[str, str]:
    return {"from": since.isoformat(), "to": until.isoformat(), "bucket": bucket}


@pytest.fixture
def db_path(tmp_path: Path) -> Path:
    return tmp_path / "test.db"


@pytest.fixture
def client(db_path: Path) -> Iterator[TestClient]:
    settings = Settings(_env_file=None, runtime="virtual", api_key="secret", db_path=db_path, fade_ms=0)
    with TestClient(create_app(settings), headers=KEY) as client:
        yield client


@pytest.fixture
def history(client: TestClient, db_path: Path) -> Iterator[Database]:
    """Второе подключение к базе устройства: через него кладём историю."""
    database = Database(db_path)
    yield database
    database.close()


@pytest.fixture
def living_room(client: TestClient) -> int:
    return client.post("/api/v1/rooms", json={"name": "Гостиная"}).json()["id"]


def device_offset(client: TestClient) -> timedelta:
    return datetime.fromisoformat(client.get("/api/v1/health").json()["time"]).utcoffset()


# ---------- Замеры ----------


def test_readings_shape_matches_contract(client: TestClient, history: Database) -> None:
    history.add_measurement(Measurement(time=at(13, 10, 5), sensor_id=1, room_id=None, lux=290.0, cct=3700))
    history.add_measurement(Measurement(time=at(13, 10, 35), sensor_id=1, room_id=None, lux=310.0, cct=3740))
    history.add_measurement(Measurement(time=at(13, 11, 0), sensor_id=1, room_id=None, lux=0.5, cct=None))

    response = client.get("/api/v1/sensors/1/readings", params=period(at(13, 10), at(13, 12), "hour"))

    assert response.status_code == 200
    body = response.json()
    assert set(body) == {"bucket", "points"}
    assert body["bucket"] == "hour"
    assert [set(point) for point in body["points"]] == [{"ts", "lux", "cct"}] * 2
    assert [(point["lux"], point["cct"]) for point in body["points"]] == [(300.0, 3720), (0.5, None)]


def test_readings_by_minute_skip_empty_minutes(client: TestClient, history: Database) -> None:
    history.add_measurement(Measurement(time=at(13, 10, 0), sensor_id=1, room_id=None, lux=100.0, cct=3000))
    history.add_measurement(Measurement(time=at(13, 10, 5), sensor_id=1, room_id=None, lux=100.0, cct=3000))

    points = client.get("/api/v1/sensors/1/readings", params=period(at(13, 9), at(13, 11), "minute")).json()["points"]

    assert len(points) == 2


def test_readings_ts_are_in_device_timezone(client: TestClient, history: Database) -> None:
    history.add_measurement(Measurement(time=at(13, 10, 30), sensor_id=1, room_id=None, lux=100.0, cct=3000))
    client_zone = timezone(device_offset(client) + timedelta(hours=1))

    points = client.get(
        "/api/v1/sensors/1/readings",
        params=period(at(13, 0).astimezone(client_zone), at(14, 0).astimezone(client_zone), "hour"),
    ).json()["points"]

    assert datetime.fromisoformat(points[0]["ts"]).utcoffset() == device_offset(client)


# ---------- Энергия ----------


def test_energy_shape_matches_contract(client: TestClient, history: Database, living_room: int) -> None:
    history.add_energy(
        [
            EnergyRecord(time=at(13, 10), lamp_id=1, room_id=living_room, energy_wh=120.0),
            EnergyRecord(time=at(14, 10), lamp_id=1, room_id=living_room, energy_wh=80.0),
            EnergyRecord(time=at(14, 11), lamp_id=8, room_id=None, energy_wh=50.0),
        ]
    )

    response = client.get("/api/v1/energy", params=period(at(13, 0), at(16, 0), "day"))

    assert response.status_code == 200
    body = response.json()
    assert set(body) == {"bucket", "points", "total_kwh", "total_cost_rub", "by_room"}
    assert body["bucket"] == "day"
    assert all(set(point) == {"ts", "energy_wh", "cost_rub"} for point in body["points"])
    assert body["by_room"] == [{"room_id": living_room, "name": "Гостиная", "energy_wh": 200.0}]
    assert sum(point["energy_wh"] for point in body["points"]) / 1000 == pytest.approx(body["total_kwh"])
    assert body["total_kwh"] == 0.25


def test_energy_filters_by_room(client: TestClient, history: Database, living_room: int) -> None:
    history.add_energy(
        [
            EnergyRecord(time=at(13, 10), lamp_id=1, room_id=living_room, energy_wh=120.0),
            EnergyRecord(time=at(13, 11), lamp_id=8, room_id=None, energy_wh=50.0),
        ]
    )

    body = client.get(
        "/api/v1/energy", params=period(at(13, 0), at(14, 0), "hour") | {"room_id": living_room}
    ).json()

    assert body["total_kwh"] == 0.12
    assert [point["energy_wh"] for point in body["points"]] == [120.0]


def test_empty_period_gives_empty_points_and_zeros(client: TestClient) -> None:
    readings = client.get("/api/v1/sensors/1/readings", params=period(at(1, 0), at(2, 0), "hour"))
    energy = client.get("/api/v1/energy", params=period(at(1, 0), at(2, 0), "day"))

    assert readings.status_code == energy.status_code == 200
    assert readings.json()["points"] == []
    assert energy.json() == {"bucket": "day", "points": [], "total_kwh": 0, "total_cost_rub": 0, "by_room": []}


# ---------- Ошибки ----------


@pytest.mark.parametrize(
    "params",
    [
        period(at(14, 0), at(13, 0), "hour"),
        period(at(13, 0), at(13, 0), "hour"),
        {"from": "2026-10-13T00:00:00", "to": "2026-10-14T00:00:00", "bucket": "hour"},
        period(at(13, 0), at(14, 0), "week"),
        {"to": at(14, 0).isoformat(), "bucket": "hour"},
    ],
    ids=["from-after-to", "empty-period", "no-timezone", "bad-bucket", "no-from"],
)
def test_bad_period_is_422(client: TestClient, params: dict[str, str]) -> None:
    assert client.get("/api/v1/sensors/1/readings", params=params).status_code == 422
    assert client.get("/api/v1/energy", params=params).status_code == 422


def test_unknown_sensor_or_room_is_404(client: TestClient) -> None:
    params = period(at(13, 0), at(14, 0), "hour")

    assert client.get("/api/v1/sensors/99/readings", params=params).status_code == 404
    assert client.get("/api/v1/energy", params=params | {"room_id": 99}).status_code == 404


def test_history_needs_key(client: TestClient) -> None:
    params = period(at(13, 0), at(14, 0), "hour")
    wrong = {"X-API-Key": "wrong"}

    assert client.get("/api/v1/sensors/1/readings", params=params, headers=wrong).status_code == 401
    assert client.get("/api/v1/energy", params=params, headers=wrong).status_code == 401
