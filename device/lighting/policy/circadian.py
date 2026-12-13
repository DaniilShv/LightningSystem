"""Циркадный режим: цветовая температура по времени суток (docs/model.md, «Циркадный режим»).

Правило только возвращает новую уставку оттенка: применяет её service,
а кривая хранится у объекта (`Site.circadian_curve`).
"""

from collections.abc import Sequence
from datetime import datetime

from lighting.domain.entities import MAX_COLOR_TEMP_K, MIN_COLOR_TEMP_K, ColorMode, CurvePoint


def color_temp_at(curve: Sequence[CurvePoint], moment: datetime) -> int:
    """Цветовая температура по кривой объекта на заданный момент времени.

    Между опорными точками температура меняется линейно. До первой точки и после
    последней держится её значение, поэтому вечерний оттенок не меняется до утра.
    """
    if not curve:
        raise ValueError("Циркадная кривая пустая")

    points = sorted(curve, key=lambda point: point.hour)
    hour = moment.hour + moment.minute / 60 + moment.second / 3600

    if hour <= points[0].hour:
        return _clamp(points[0].color_temp_k)
    if hour >= points[-1].hour:
        return _clamp(points[-1].color_temp_k)

    for left, right in zip(points, points[1:]):
        if not left.hour <= hour <= right.hour:
            continue
        if right.hour == left.hour:
            # Две точки на одном часе — берём вторую, иначе деление на ноль.
            return _clamp(right.color_temp_k)
        share = (hour - left.hour) / (right.hour - left.hour)
        kelvin = left.color_temp_k + (right.color_temp_k - left.color_temp_k) * share
        return _clamp(round(kelvin))

    return _clamp(points[-1].color_temp_k)


def circadian_color_temp(
    curve: Sequence[CurvePoint],
    moment: datetime,
    current_color_temp_k: float,
    color_mode: ColorMode,
) -> int | None:
    """Новая уставка оттенка по циркадной кривой или None, если менять нечего.

    В ручном режиме оттенка правило молчит: человек выбрал свой K (инвариант 9).
    """
    if color_mode is not ColorMode.CIRCADIAN:
        return None

    target = color_temp_at(curve, moment)
    if target == round(current_color_temp_k):
        return None
    return target


def _clamp(kelvin: float) -> int:
    return max(MIN_COLOR_TEMP_K, min(MAX_COLOR_TEMP_K, int(kelvin)))
