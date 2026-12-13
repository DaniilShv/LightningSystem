import sqlite3
import threading
from collections.abc import Sequence
from datetime import datetime, timezone
from pathlib import Path

from lighting.domain import (
    ColorMode,
    EnergyRecord,
    Lamp,
    LampPins,
    Measurement,
    Mode,
    Room,
    Sensor,
    SensorConnection,
    Site,
)
from lighting.storage.registry import Registry

SCHEMA = """
CREATE TABLE IF NOT EXISTS site (
    id INTEGER PRIMARY KEY CHECK (id = 1),
    name TEXT NOT NULL,
    tariff_rub_per_kwh REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS rooms (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    target_lux REAL NOT NULL,
    mode TEXT NOT NULL,
    brightness REAL NOT NULL,
    last_brightness REAL NOT NULL,
    color_mode TEXT NOT NULL,
    color_temp_k REAL NOT NULL
);
CREATE TABLE IF NOT EXISTS lamps (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL,
    relay_pin INTEGER NOT NULL,
    warm_pin INTEGER NOT NULL,
    cool_pin INTEGER NOT NULL,
    max_power_w REAL NOT NULL,
    room_id INTEGER
);
CREATE TABLE IF NOT EXISTS sensors (
    id INTEGER PRIMARY KEY,
    name TEXT NOT NULL,
    bus TEXT NOT NULL,
    address INTEGER NOT NULL,
    mux_channel INTEGER,
    room_id INTEGER
);
CREATE TABLE IF NOT EXISTS measurements (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ts TEXT NOT NULL,              -- ISO 8601 в UTC
    sensor_id INTEGER NOT NULL,
    room_id INTEGER,               -- комната датчика на момент замера
    lux REAL NOT NULL,
    cct INTEGER                    -- NULL, если освещённость < 1 lux
);
CREATE INDEX IF NOT EXISTS idx_measurements_sensor_ts ON measurements (sensor_id, ts);
CREATE TABLE IF NOT EXISTS energy (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    ts TEXT NOT NULL,              -- конец интервала накопления, ISO 8601 в UTC
    lamp_id INTEGER NOT NULL,
    room_id INTEGER,               -- комната лампы на момент замера (инвариант 12)
    energy_wh REAL NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_energy_ts ON energy (ts);
"""


class Database:
    """Хранение в SQLite: объект, комнаты, реестры ламп и датчиков, привязки, история.

    Сохраняются уставки и привязки (инвариант 11), замеры датчиков и энергия ламп.
    Фактическая яркость ламп и текущие показания датчиков не сохраняются: после
    перезапуска лампы плавно доходят до сохранённой уставки.

    Соединение одно на всё устройство, а пользуются им разные потоки: запросы API
    (через service) и циклы telemetry. Поэтому каждый метод работает под замком базы.
    """

    def __init__(self, path: Path | str) -> None:
        self._connection = sqlite3.connect(path, check_same_thread=False)
        self._connection.row_factory = sqlite3.Row
        # RLock: seed внутри вызывает is_empty, тот же поток берёт замок повторно.
        self._lock = threading.RLock()
        self._connection.executescript(SCHEMA)

    def close(self) -> None:
        with self._lock:
            self._connection.close()

    def is_empty(self) -> bool:
        with self._lock:
            return self._connection.execute("SELECT COUNT(*) FROM site").fetchone()[0] == 0

    def seed(self, registry: Registry) -> None:
        """Залить реестры из device.toml. Только в пустую базу: дальше главная — база."""
        with self._lock:
            if not self.is_empty():
                raise RuntimeError("База уже заполнена")
            with self._connection:
                self._connection.execute(
                    "INSERT INTO site (id, name, tariff_rub_per_kwh) VALUES (1, ?, ?)",
                    (registry.site.name, registry.site.tariff_rub_per_kwh),
                )
                self._connection.executemany(
                    "INSERT INTO lamps (id, name, relay_pin, warm_pin, cool_pin, max_power_w, room_id)"
                    " VALUES (?, ?, ?, ?, ?, ?, NULL)",
                    [
                        (lamp.id, lamp.name, lamp.pins.relay, lamp.pins.warm, lamp.pins.cool, lamp.max_power_w)
                        for lamp in registry.lamps
                    ],
                )
                self._connection.executemany(
                    "INSERT INTO sensors (id, name, bus, address, mux_channel, room_id) VALUES (?, ?, ?, ?, ?, NULL)",
                    [
                        (
                            sensor.id,
                            sensor.name,
                            sensor.connection.bus,
                            sensor.connection.address,
                            sensor.connection.mux_channel,
                        )
                        for sensor in registry.sensors
                    ],
                )

    # ---------- Объект ----------

    def load_site(self) -> Site:
        with self._lock:
            row = self._connection.execute("SELECT name, tariff_rub_per_kwh FROM site WHERE id = 1").fetchone()
        return Site(name=row["name"], tariff_rub_per_kwh=row["tariff_rub_per_kwh"])

    def save_site(self, site: Site) -> None:
        with self._lock, self._connection:
            self._connection.execute(
                "UPDATE site SET name = ?, tariff_rub_per_kwh = ? WHERE id = 1",
                (site.name, site.tariff_rub_per_kwh),
            )

    # ---------- Комнаты ----------

    def load_rooms(self) -> list[Room]:
        with self._lock:
            rows = self._connection.execute("SELECT * FROM rooms ORDER BY id").fetchall()
        return [_room_from_row(row) for row in rows]

    def insert_room(self, name: str, target_lux: float) -> Room:
        # Создаём сущность до вставки, чтобы проверки Room сработали раньше записи в базу.
        draft = Room(id=0, name=name, target_lux=target_lux)
        with self._lock, self._connection:
            cursor = self._connection.execute(
                "INSERT INTO rooms (name, target_lux, mode, brightness, last_brightness, color_mode, color_temp_k)"
                " VALUES (?, ?, ?, ?, ?, ?, ?)",
                (
                    draft.name,
                    draft.target_lux,
                    draft.mode.value,
                    draft.brightness,
                    draft.last_brightness,
                    draft.color_mode.value,
                    draft.color_temp_k,
                ),
            )
        return Room(id=cursor.lastrowid, name=name, target_lux=target_lux)

    def save_room(self, room: Room) -> None:
        with self._lock, self._connection:
            self._connection.execute(
                "UPDATE rooms SET name = ?, target_lux = ?, mode = ?, brightness = ?, last_brightness = ?,"
                " color_mode = ?, color_temp_k = ? WHERE id = ?",
                (
                    room.name,
                    room.target_lux,
                    room.mode.value,
                    room.brightness,
                    room.last_brightness,
                    room.color_mode.value,
                    room.color_temp_k,
                    room.id,
                ),
            )

    def delete_room(self, room_id: int) -> None:
        """Удалить комнату и отвязать от неё лампы и датчик одной транзакцией (инвариант 3)."""
        with self._lock, self._connection:
            self._connection.execute("UPDATE lamps SET room_id = NULL WHERE room_id = ?", (room_id,))
            self._connection.execute("UPDATE sensors SET room_id = NULL WHERE room_id = ?", (room_id,))
            self._connection.execute("DELETE FROM rooms WHERE id = ?", (room_id,))

    # ---------- Лампы и датчики ----------

    def load_lamps(self) -> list[Lamp]:
        with self._lock:
            rows = self._connection.execute("SELECT * FROM lamps ORDER BY id").fetchall()
        return [
            Lamp(
                id=row["id"],
                name=row["name"],
                pins=LampPins(relay=row["relay_pin"], warm=row["warm_pin"], cool=row["cool_pin"]),
                max_power_w=row["max_power_w"],
                room_id=row["room_id"],
            )
            for row in rows
        ]

    def save_lamp(self, lamp: Lamp) -> None:
        """Сохранить имя и привязку. Фактическая яркость не хранится."""
        with self._lock, self._connection:
            self._connection.execute(
                "UPDATE lamps SET name = ?, room_id = ? WHERE id = ?", (lamp.name, lamp.room_id, lamp.id)
            )

    def load_sensors(self) -> list[Sensor]:
        with self._lock:
            rows = self._connection.execute("SELECT * FROM sensors ORDER BY id").fetchall()
        return [
            Sensor(
                id=row["id"],
                name=row["name"],
                connection=SensorConnection(
                    bus=row["bus"], address=row["address"], mux_channel=row["mux_channel"]
                ),
                room_id=row["room_id"],
            )
            for row in rows
        ]

    def save_sensor(self, sensor: Sensor) -> None:
        """Сохранить имя и привязку. Показания и статус не хранятся."""
        with self._lock, self._connection:
            self._connection.execute(
                "UPDATE sensors SET name = ?, room_id = ? WHERE id = ?", (sensor.name, sensor.room_id, sensor.id)
            )

    # ---------- История: замеры и энергия ----------

    def add_measurement(self, measurement: Measurement) -> None:
        """Записать один замер датчика."""
        with self._lock, self._connection:
            self._connection.execute(
                "INSERT INTO measurements (ts, sensor_id, room_id, lux, cct) VALUES (?, ?, ?, ?, ?)",
                (
                    _to_db(measurement.time),
                    measurement.sensor_id,
                    measurement.room_id,
                    measurement.lux,
                    measurement.cct,
                ),
            )

    def load_measurements(self, sensor_id: int, since: datetime, until: datetime) -> list[Measurement]:
        """Замеры одного датчика за период [since, until), по возрастанию времени."""
        with self._lock:
            rows = self._connection.execute(
                "SELECT ts, sensor_id, room_id, lux, cct FROM measurements"
                " WHERE sensor_id = ? AND ts >= ? AND ts < ? ORDER BY ts",
                (sensor_id, _to_db(since), _to_db(until)),
            ).fetchall()
        return [
            Measurement(
                time=_from_db(row["ts"]),
                sensor_id=row["sensor_id"],
                room_id=row["room_id"],
                lux=row["lux"],
                cct=row["cct"],
            )
            for row in rows
        ]

    def add_energy(self, records: Sequence[EnergyRecord]) -> None:
        """Записать пачку накопленной энергии (обычно по одной строке на лампу) одной транзакцией."""
        with self._lock, self._connection:
            self._connection.executemany(
                "INSERT INTO energy (ts, lamp_id, room_id, energy_wh) VALUES (?, ?, ?, ?)",
                [(_to_db(record.time), record.lamp_id, record.room_id, record.energy_wh) for record in records],
            )

    def load_energy(self, since: datetime, until: datetime, room_id: int | None = None) -> list[EnergyRecord]:
        """Энергия за период [since, until), по возрастанию времени; room_id=None — по всем комнатам."""
        query = "SELECT ts, lamp_id, room_id, energy_wh FROM energy WHERE ts >= ? AND ts < ?"
        params: list[object] = [_to_db(since), _to_db(until)]
        if room_id is not None:
            query += " AND room_id = ?"
            params.append(room_id)
        with self._lock:
            rows = self._connection.execute(query + " ORDER BY ts", params).fetchall()
        return [
            EnergyRecord(
                time=_from_db(row["ts"]),
                lamp_id=row["lamp_id"],
                room_id=row["room_id"],
                energy_wh=row["energy_wh"],
            )
            for row in rows
        ]


def _to_db(moment: datetime) -> str:
    """Время для базы — всегда в UTC.

    Границы периода приходят от клиента в его часовом поясе, а записи — в поясе устройства.
    Строки ISO с разными поясами нельзя сравнивать как строки, а в одном поясе (UTC) — можно.
    """
    if moment.tzinfo is None:
        raise ValueError(f"Время без часового пояса нельзя сохранить в историю: {moment}")
    return moment.astimezone(timezone.utc).isoformat()


def _from_db(text: str) -> datetime:
    return datetime.fromisoformat(text)


def _room_from_row(row: sqlite3.Row) -> Room:
    return Room(
        id=row["id"],
        name=row["name"],
        target_lux=row["target_lux"],
        mode=Mode(row["mode"]),
        brightness=row["brightness"],
        last_brightness=row["last_brightness"],
        color_mode=ColorMode(row["color_mode"]),
        color_temp_k=row["color_temp_k"],
    )
