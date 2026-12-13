"""Тесты циркадного регулятора: кривая, интерполяция, ручной режим."""

from datetime import datetime

import pytest

from lighting.domain.entities import DEFAULT_CIRCADIAN_CURVE, ColorMode, CurvePoint
from lighting.policy import circadian_color_temp, color_temp_at


def at(hour: int, minute: int = 0) -> datetime:
    return datetime(2026, 11, 30, hour, minute).astimezone()


def test_curve_points_are_exact() -> None:
    for point in DEFAULT_CIRCADIAN_CURVE:
        assert color_temp_at(DEFAULT_CIRCADIAN_CURVE, at(int(point.hour))) == point.color_temp_k


def test_interpolates_between_points() -> None:
    # 6:00 — 2700 K, 9:00 — 5000 K; в 7:30 половина пути.
    assert color_temp_at(DEFAULT_CIRCADIAN_CURVE, at(7, 30)) == 3850


def test_evening_shade_holds_until_morning() -> None:
    # После последней точки (22:00) оттенок до утра не меняется.
    assert color_temp_at(DEFAULT_CIRCADIAN_CURVE, at(23, 30)) == 2700
    assert color_temp_at(DEFAULT_CIRCADIAN_CURVE, at(3)) == 2700


def test_single_point_curve_is_constant() -> None:
    curve = [CurvePoint(12, 4000)]

    assert color_temp_at(curve, at(3)) == 4000
    assert color_temp_at(curve, at(23)) == 4000


def test_empty_curve_is_rejected() -> None:
    with pytest.raises(ValueError):
        color_temp_at([], at(12))


def test_values_are_clamped_to_lamp_range() -> None:
    curve = [CurvePoint(0, 1000), CurvePoint(12, 9000)]

    assert color_temp_at(curve, at(0)) == 2700
    assert color_temp_at(curve, at(12)) == 6500


def test_equal_hours_do_not_divide_by_zero() -> None:
    curve = [CurvePoint(6, 3000), CurvePoint(6, 4000), CurvePoint(12, 5000)]

    assert color_temp_at(curve, at(8)) == 4333


def test_manual_shade_mode_returns_nothing() -> None:
    assert circadian_color_temp(DEFAULT_CIRCADIAN_CURVE, at(13), 4000, ColorMode.MANUAL) is None


def test_same_value_returns_nothing() -> None:
    """Ровно нужный K уже стоит — уставку не дёргаем."""
    assert circadian_color_temp(DEFAULT_CIRCADIAN_CURVE, at(13), 6000, ColorMode.CIRCADIAN) is None


def test_circadian_mode_returns_new_shade() -> None:
    assert circadian_color_temp(DEFAULT_CIRCADIAN_CURVE, at(9), 2700, ColorMode.CIRCADIAN) == 5000
