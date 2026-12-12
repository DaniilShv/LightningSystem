import sqlite3
import threading
from datetime import datetime, timedelta, timezone
from pathlib import Path

import pytest

from lighting.domain import (
    ColorMode,
    EnergyRecord,
    Measurement,
    Mode,
    Site,
    bind_lamp,
    bind_sensor,
    set_brightness,
    set_color_temp,
)
from lighting.runtime.config import DEVICE_DIR
from lighting.storage import Database, load_registry

REGISTRY_PATH = DEVICE_DIR / "device.toml"

LAMP = """
[[lamps]]
id = {id}
name = "Лампа {id}"
pins = {{ relay = {relay}, warm = {warm}, cool = {cool} }}
max_power_w = 10
lux_at_full = 100
"""
SITE = '[site]\nname = "Тест"\ntariff_rub_per_kwh = 5.0\n'


def write_registry(tmp_path: Path, text: str) -> Path:
    path = tmp_path / "device.toml"
    path.write_text(text, encoding="utf-8")
    return path


# ---------- Реестр device.toml ----------


def test_project_registry_loads() -> None:
    registry = load_registry(REGISTRY_PATH)

    assert len(registry.lamps) == 8
    assert len(registry.sensors) == 3
    assert registry.lamps[0].pins.relay == 5
    assert registry.sensors[0].connection.address == 0x29
    assert registry.lux_at_full[1] == 400
    assert registry.window[2] == 0.8
    assert registry.sees_lamps == {1: [1, 2, 3], 2: [4, 5], 3: [6, 7]}


def test_sensor_without_mux_channel_is_direct(tmp_path: Path) -> None:
    path = write_registry(
        tmp_path, SITE + '[[sensors]]\nid = 1\nname = "Д"\nbus = "I2C-1"\naddress = 0x29\nwindow = 1.0\n'
    )

    assert load_registry(path).sensors[0].connection.mux_channel is None


def test_duplicate_pin_is_rejected(tmp_path: Path) -> None:
    path = write_registry(
        tmp_path,
        SITE + LAMP.format(id=1, relay=5, warm=17, cool=27) + LAMP.format(id=2, relay=6, warm=17, cool=24),
    )

    with pytest.raises(ValueError, match="GPIO17"):
        load_registry(path)


def test_pin_outside_free_range_is_rejected(tmp_path: Path) -> None:
    path = write_registry(tmp_path, SITE + LAMP.format(id=1, relay=2, warm=17, cool=27))

    with pytest.raises(ValueError, match="GPIO2"):
        load_registry(path)


def test_duplicate_lamp_id_is_rejected(tmp_path: Path) -> None:
    path = write_registry(
        tmp_path, SITE + LAMP.format(id=1, relay=5, warm=17, cool=27) + LAMP.format(id=1, relay=6, warm=23, cool=24)
    )

    with pytest.raises(ValueError, match="id"):
        load_registry(path)


def test_sees_lamps_must_reference_existing_lamps(tmp_path: Path) -> None:
    sensor = '[[sensors]]\nid = 1\nname = "Д"\nbus = "I2C-1"\naddress = 0x29\nwindow = 1.0\nsees_lamps = [1, 9]\n'
    path = write_registry(tmp_path, SITE + LAMP.format(id=1, relay=5, warm=17, cool=27) + sensor)

    with pytest.raises(ValueError, match="sees_lamps"):
        load_registry(path)


def test_mux_channel_outside_range_is_rejected(tmp_path: Path) -> None:
    sensor = '[[sensors]]\nid = 1\nname = "Д"\nbus = "I2C-1"\naddress = 0x29\nmux_channel = 8\nwindow = 1.0\n'
    path = write_registry(tmp_path, SITE + sensor)

    with pytest.raises(ValueError, match="mux_channel"):
        load_registry(path)


def test_several_sensors_need_own_mux_channels(tmp_path: Path) -> None:
    sensor = '[[sensors]]\nid = {id}\nname = "Д"\nbus = "I2C-1"\naddress = 0x29\nwindow = 1.0\n'
    path = write_registry(tmp_path, SITE + sensor.format(id=1) + sensor.format(id=2))

    with pytest.raises(ValueError, match="mux_channel"):
        load_registry(path)


# ---------- База ----------


@pytest.fixture
def database() -> Database:
    database = Database(":memory:")
    database.seed(load_registry(REGISTRY_PATH))
    return database


def test_seed_fills_registries_once(database: Database) -> None:
    assert not database.is_empty()
    assert len(database.load_lamps()) == 8
    assert len(database.load_sensors()) == 3
    assert database.load_site().name == "Квартира"

    with pytest.raises(RuntimeError):
        database.seed(load_registry(REGISTRY_PATH))


def test_new_room_gets_id_and_defaults(database: Database) -> None:
    first = database.insert_room("Гостиная", 300)
    second = database.insert_room("Кухня", 400)

    assert (first.id, second.id) == (1, 2)
    assert database.load_rooms() == [first, second]
    assert first.mode is Mode.MANUAL and first.brightness == 0


def test_room_setpoints_and_modes_round_trip(database: Database) -> None:
    room = database.insert_room("Гостиная", 300)
    room = set_color_temp(set_brightness(room, 62), 3500)

    database.save_room(room)

    assert database.load_rooms() == [room]
    assert database.load_rooms()[0].color_mode is ColorMode.MANUAL


def test_bindings_round_trip(database: Database) -> None:
    room = database.insert_room("Гостиная", 300)
    lamp = bind_lamp(database.load_lamps()[0], room.id)
    sensor = bind_sensor(database.load_sensors()[0], room.id, database.load_sensors())

    database.save_lamp(lamp)
    database.save_sensor(sensor)

    assert database.load_lamps()[0].room_id == room.id
    assert database.load_sensors()[0].room_id == room.id


def test_deleting_room_unbinds_lamps_and_sensor(database: Database) -> None:
    """Инвариант 3: удаление комнаты не удаляет лампы и датчик."""
    room = database.insert_room("Гостиная", 300)
    database.save_lamp(bind_lamp(database.load_lamps()[0], room.id))
    database.save_sensor(bind_sensor(database.load_sensors()[0], room.id, []))

    database.delete_room(room.id)

    assert database.load_rooms() == []
    assert len(database.load_lamps()) == 8
    assert database.load_lamps()[0].room_id is None
    assert database.load_sensors()[0].room_id is None


def test_site_round_trip(database: Database) -> None:
    database.save_site(Site(name="Офис", tariff_rub_per_kwh=7.5))

    assert database.load_site() == Site(name="Офис", tariff_rub_per_kwh=7.5)


def test_data_survives_restart(tmp_path: Path) -> None:
    """Инвариант 11: комнаты, уставки и привязки сохраняются между запусками."""
    path = tmp_path / "lighting.db"
    database = Database(path)
    database.seed(load_registry(REGISTRY_PATH))
    room = set_brightness(database.insert_room("Гостиная", 300), 40)
    database.save_room(room)
    database.save_lamp(bind_lamp(database.load_lamps()[2], room.id))
    database.close()

    reopened = Database(path)

    assert not reopened.is_empty()
    assert reopened.load_rooms() == [room]
    assert reopened.load_lamps()[2].room_id == room.id
    reopened.close()


# ---------- История: замеры и энергия ----------

DEVICE_TZ = timezone(timedelta(hours=5))
CLIENT_TZ = timezone(timedelta(hours=3))
EVENING = datetime(2026, 11, 30, 19, 0, tzinfo=DEVICE_TZ)


def measurement(minutes: int, sensor_id: int = 1, lux: float = 300.0, cct: int | None = 4000) -> Measurement:
    return Measurement(
        time=EVENING + timedelta(minutes=minutes), sensor_id=sensor_id, room_id=1, lux=lux, cct=cct
    )


def energy(minutes: int, lamp_id: int, room_id: int | None, energy_wh: float = 0.1) -> EnergyRecord:
    return EnergyRecord(time=EVENING + timedelta(minutes=minutes), lamp_id=lamp_id, room_id=room_id, energy_wh=energy_wh)


def test_measurement_round_trip(database: Database) -> None:
    database.add_measurement(measurement(0, lux=296.4, cct=3720))

    (loaded,) = database.load_measurements(1, EVENING, EVENING + timedelta(hours=1))

    assert (loaded.sensor_id, loaded.room_id, loaded.lux, loaded.cct) == (1, 1, 296.4, 3720)
    # Время возвращается в UTC, но это тот же момент.
    assert loaded.time == EVENING
    assert loaded.time.utcoffset() == timedelta(0)


def test_measurement_without_cct_is_stored_as_null(database: Database) -> None:
    database.add_measurement(measurement(0, lux=0.4, cct=None))

    assert database.load_measurements(1, EVENING, EVENING + timedelta(hours=1))[0].cct is None


def test_measurements_are_selected_by_period(database: Database) -> None:
    for minutes in (-1, 0, 30, 59, 60):
        database.add_measurement(measurement(minutes))

    loaded = database.load_measurements(1, EVENING, EVENING + timedelta(hours=1))

    # [since, until): запись ровно в since попадает, ровно в until — нет.
    assert [m.time for m in loaded] == [EVENING + timedelta(minutes=m) for m in (0, 30, 59)]


def test_measurements_come_sorted_by_time(database: Database) -> None:
    for minutes in (30, 10, 20):
        database.add_measurement(measurement(minutes))

    loaded = database.load_measurements(1, EVENING, EVENING + timedelta(hours=1))

    assert [m.time for m in loaded] == sorted(m.time for m in loaded)


def test_sensors_are_not_mixed(database: Database) -> None:
    database.add_measurement(measurement(0, sensor_id=1, lux=100))
    database.add_measurement(measurement(0, sensor_id=2, lux=200))

    period = (EVENING, EVENING + timedelta(hours=1))

    assert [m.lux for m in database.load_measurements(1, *period)] == [100]
    assert [m.lux for m in database.load_measurements(2, *period)] == [200]


def test_period_in_client_time_zone_selects_correct_records(database: Database) -> None:
    """Клиент в +03:00, устройство в +05:00: 17:00 у клиента — это 19:00 у устройства."""
    database.add_measurement(measurement(0))
    database.add_measurement(measurement(90))

    since = datetime(2026, 11, 30, 17, 0, tzinfo=CLIENT_TZ)
    loaded = database.load_measurements(1, since, since + timedelta(hours=1))

    assert [m.time for m in loaded] == [EVENING]


def test_time_without_time_zone_is_rejected(database: Database) -> None:
    naive = datetime(2026, 11, 30, 19, 0)

    with pytest.raises(ValueError):
        database.add_measurement(Measurement(time=naive, sensor_id=1, room_id=1, lux=1.0, cct=None))
    with pytest.raises(ValueError):
        database.load_measurements(1, naive, naive + timedelta(hours=1))


def test_energy_batch_and_room_filter(database: Database) -> None:
    database.add_energy([energy(0, lamp_id=1, room_id=1), energy(0, lamp_id=4, room_id=2), energy(0, lamp_id=8, room_id=None)])

    period = (EVENING, EVENING + timedelta(hours=1))
    everything = database.load_energy(*period)
    living_room = database.load_energy(*period, room_id=1)

    assert len(everything) == 3
    assert [(r.lamp_id, r.room_id) for r in living_room] == [(1, 1)]
    assert everything[0].energy_wh == 0.1


def test_energy_keeps_room_of_the_moment(database: Database) -> None:
    """Инвариант 12: строка хранит комнату на момент замера, а не текущую привязку лампы."""
    database.add_energy([energy(0, lamp_id=1, room_id=1)])
    database.add_energy([energy(10, lamp_id=1, room_id=2)])

    period = (EVENING, EVENING + timedelta(hours=1))

    assert [r.time for r in database.load_energy(*period, room_id=1)] == [EVENING]
    assert [r.time for r in database.load_energy(*period, room_id=2)] == [EVENING + timedelta(minutes=10)]


def test_empty_period_gives_empty_lists(database: Database) -> None:
    period = (EVENING, EVENING + timedelta(hours=1))

    assert database.load_measurements(1, *period) == []
    assert database.load_energy(*period) == []


def test_history_survives_restart(tmp_path: Path) -> None:
    path = tmp_path / "lighting.db"
    database = Database(path)
    database.add_measurement(measurement(0))
    database.add_energy([energy(0, lamp_id=1, room_id=1)])
    database.close()

    reopened = Database(path)
    period = (EVENING, EVENING + timedelta(hours=1))

    assert len(reopened.load_measurements(1, *period)) == 1
    assert len(reopened.load_energy(*period)) == 1
    reopened.close()


def test_old_database_gets_history_tables(tmp_path: Path) -> None:
    """База, созданная до появления истории, при открытии получает новые таблицы, а старые данные на месте."""
    path = tmp_path / "lighting.db"
    old = sqlite3.connect(path)
    old.executescript(
        "CREATE TABLE site (id INTEGER PRIMARY KEY CHECK (id = 1), name TEXT NOT NULL, tariff_rub_per_kwh REAL NOT NULL);"
        "INSERT INTO site VALUES (1, 'Квартира', 6.0);"
    )
    old.close()

    database = Database(path)
    database.add_measurement(measurement(0))

    assert database.load_site().name == "Квартира"
    assert len(database.load_measurements(1, EVENING, EVENING + timedelta(hours=1))) == 1
    database.close()


def test_parallel_writes_from_two_threads(tmp_path: Path) -> None:
    """Историю пишет цикл telemetry, комнаты — запросы API: одна база, разные потоки."""
    database = Database(tmp_path / "lighting.db")

    def write(sensor_id: int) -> None:
        for minutes in range(500):
            database.add_measurement(measurement(minutes, sensor_id=sensor_id))

    threads = [threading.Thread(target=write, args=(sensor_id,)) for sensor_id in (1, 2)]
    for thread in threads:
        thread.start()
    for thread in threads:
        thread.join()

    period = (EVENING, EVENING + timedelta(days=1))
    assert len(database.load_measurements(1, *period)) == 500
    assert len(database.load_measurements(2, *period)) == 500
    database.close()
