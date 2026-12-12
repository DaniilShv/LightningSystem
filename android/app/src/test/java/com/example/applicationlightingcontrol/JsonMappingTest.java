package com.example.applicationlightingcontrol;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.example.applicationlightingcontrol.network.dto.ControlRequest;
import com.example.applicationlightingcontrol.network.dto.EnergyReportDto;
import com.example.applicationlightingcontrol.network.dto.PowerRequest;
import com.example.applicationlightingcontrol.network.dto.RoomDto;
import com.example.applicationlightingcontrol.network.dto.SiteDto;
import com.example.applicationlightingcontrol.network.dto.SiteUpdateRequest;
import com.example.applicationlightingcontrol.network.dto.UpdateNameRequest;
import com.example.applicationlightingcontrol.network.dto.UpdateRoomRequest;
import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import org.junit.Test;

public class JsonMappingTest {

    private final Gson gson = new GsonBuilder()
            .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
            .create();

    @Test
    public void parsesRoomFromApiExample() {
        String json = "{"
                + "\"id\":1,"
                + "\"name\":\"Гостиная\","
                + "\"is_on\":true,"
                + "\"mode\":\"auto\","
                + "\"brightness\":62,"
                + "\"last_brightness\":62,"
                + "\"target_lux\":300,"
                + "\"color_mode\":\"circadian\","
                + "\"color_temp_k\":3500,"
                + "\"sensor\":{\"id\":1,\"status\":\"online\",\"lux\":296.4,\"cct\":3720},"
                + "\"lamps\":[{\"id\":1,\"name\":\"Люстра\",\"brightness\":61.8,"
                + "\"color_temp_k\":3510,\"power_w\":8.1}],"
                + "\"power_w\":11.6"
                + "}";

        RoomDto room = gson.fromJson(json, RoomDto.class);

        assertTrue(room.isOn);
        assertEquals(62, room.brightness, 0.01);
        assertEquals(3500, room.colorTempK, 0.01);
        assertEquals(296.4, room.sensor.lux, 0.01);
        assertEquals(Integer.valueOf(3720), room.sensor.cct);
        assertNotNull(room.lamps);
        assertEquals(1, room.lamps.size());
        assertEquals(8.1, room.lamps.get(0).powerW, 0.01);
    }

    @Test
    public void sendsOnlyFilledControlFields() {
        ControlRequest request = new ControlRequest();
        request.colorTempK = 3500;

        assertEquals("{\"color_temp_k\":3500}", gson.toJson(request));
    }

    @Test
    public void sendsPowerFlag() {
        assertEquals("{\"on\":true}", gson.toJson(new PowerRequest(true)));
        assertFalse(gson.toJson(new PowerRequest(false)).contains("true"));
    }

    @Test
    public void parsesSiteAndSendsOnlyTariff() {
        SiteDto site = gson.fromJson(
                "{\"name\":\"Квартира\",\"tariff_rub_per_kwh\":5.5}", SiteDto.class);

        assertEquals("Квартира", site.name);
        assertEquals(5.5, site.tariffRubPerKwh, 0.001);
        assertEquals("{\"tariff_rub_per_kwh\":5.5}", gson.toJson(new SiteUpdateRequest(5.5)));
    }

    @Test
    public void parsesEnergyReport() {
        String json = "{"
                + "\"bucket\":\"day\","
                + "\"points\":[{\"ts\":\"2026-10-13T00:00:00+05:00\","
                + "\"energy_wh\":182.4,\"cost_rub\":1.09}],"
                + "\"total_kwh\":1.31,"
                + "\"total_cost_rub\":7.86,"
                + "\"by_room\":[{\"room_id\":1,\"name\":\"Гостиная\",\"energy_wh\":702.5}]"
                + "}";

        EnergyReportDto report = gson.fromJson(json, EnergyReportDto.class);

        assertEquals("day", report.bucket);
        assertEquals(1, report.points.size());
        assertEquals(182.4, report.points.get(0).energyWh, 0.01);
        assertEquals(1.09, report.points.get(0).costRub, 0.01);
        assertEquals(1.31, report.totalKwh, 0.001);
        assertEquals(7.86, report.totalCostRub, 0.001);
        assertEquals("Гостиная", report.byRoom.get(0).name);
    }

    @Test
    public void sendsRoomAndDeviceUpdates() {
        assertEquals("{\"name\":\"Спальня\",\"target_lux\":250.0}",
                gson.toJson(new UpdateRoomRequest("Спальня", 250)));
        assertEquals("{\"name\":\"Люстра\"}",
                gson.toJson(new UpdateNameRequest("Люстра")));
    }
}
