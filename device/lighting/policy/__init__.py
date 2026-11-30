"""Регуляторы: авто-режим (целевые lux -> уставка яркости) и циркадный режим (время суток -> K).

Чистый модуль: только возвращает решения, сам ничего не применяет. Зависит только от domain.
"""

from lighting.policy.auto import auto_brightness
from lighting.policy.circadian import circadian_color_temp, color_temp_at

__all__ = ["auto_brightness", "circadian_color_temp", "color_temp_at"]
