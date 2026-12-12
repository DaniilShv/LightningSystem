package com.example.applicationlightingcontrol.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.example.applicationlightingcontrol.network.ApiConfig;

/**
 * Адрес устройства и API-ключ. Хранятся в SharedPreferences на телефоне.
 * Это учебный проект, поэтому ключ лежит обычным текстом, но в логи не попадает.
 */
public class DeviceSettings {

    private static final String PREFS = "device_settings";
    private static final String KEY_ADDRESS = "address";
    private static final String KEY_API_KEY = "api_key";

    private final SharedPreferences prefs;

    public DeviceSettings(Context context) {
        prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public String getAddress() {
        return prefs.getString(KEY_ADDRESS, "");
    }

    public String getApiKey() {
        return prefs.getString(KEY_API_KEY, "");
    }

    public boolean hasAddress() {
        return !getAddress().isEmpty();
    }

    public String getBaseUrl() {
        return ApiConfig.normalizeBaseUrl(getAddress());
    }

    public void save(String address, String apiKey) {
        prefs.edit()
                .putString(KEY_ADDRESS, address.trim())
                .putString(KEY_API_KEY, apiKey.trim())
                .apply();
    }
}
