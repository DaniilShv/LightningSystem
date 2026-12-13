package com.example.applicationlightingcontrol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.example.applicationlightingcontrol.network.ApiConfig;

import org.junit.Test;

public class ApiConfigTest {

    @Test
    public void addsHttpSchemeAndApiPath() {
        assertEquals("http://192.168.1.50:8000/api/v1/",
                ApiConfig.normalizeBaseUrl("192.168.1.50:8000"));
    }

    @Test
    public void keepsHttpsAndTrimsTrailingSlash() {
        assertEquals("https://example.com/api/v1/",
                ApiConfig.normalizeBaseUrl("https://example.com/"));
    }

    @Test
    public void doesNotDuplicateApiPath() {
        assertEquals("http://10.0.2.2:8000/api/v1/",
                ApiConfig.normalizeBaseUrl("http://10.0.2.2:8000/api/v1/"));
    }

    @Test
    public void trimsSpaces() {
        assertEquals("http://10.0.2.2:8000/api/v1/",
                ApiConfig.normalizeBaseUrl("  10.0.2.2:8000  "));
    }

    @Test
    public void rejectsEmptyAddress() {
        assertThrows(IllegalArgumentException.class,
                () -> ApiConfig.normalizeBaseUrl("   "));
    }
}
