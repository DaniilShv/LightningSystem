package com.example.applicationlightingcontrol.network;

import com.example.applicationlightingcontrol.network.dto.AuthCheckDto;
import com.example.applicationlightingcontrol.network.dto.ControlRequest;
import com.example.applicationlightingcontrol.network.dto.CreateRoomRequest;
import com.example.applicationlightingcontrol.network.dto.EnergyReportDto;
import com.example.applicationlightingcontrol.network.dto.HealthDto;
import com.example.applicationlightingcontrol.network.dto.LampDto;
import com.example.applicationlightingcontrol.network.dto.PowerRequest;
import com.example.applicationlightingcontrol.network.dto.RoomDto;
import com.example.applicationlightingcontrol.network.dto.SensorDto;
import com.example.applicationlightingcontrol.network.dto.SiteDto;
import com.example.applicationlightingcontrol.network.dto.SiteUpdateRequest;
import com.example.applicationlightingcontrol.network.dto.UpdateNameRequest;
import com.example.applicationlightingcontrol.network.dto.UpdateRoomRequest;

import java.util.List;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.DELETE;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.PUT;
import retrofit2.http.Path;
import retrofit2.http.Query;

public interface LightingApi {

    @GET("health")
    Call<HealthDto> health();

    @GET("auth/check")
    Call<AuthCheckDto> checkAuth();

    @GET("site")
    Call<SiteDto> getSite();

    @PATCH("site")
    Call<SiteDto> updateSite(@Body SiteUpdateRequest body);

    @GET("rooms")
    Call<List<RoomDto>> getRooms();

    @POST("rooms")
    Call<RoomDto> createRoom(@Body CreateRoomRequest body);

    @PATCH("rooms/{id}")
    Call<RoomDto> updateRoom(@Path("id") int roomId, @Body UpdateRoomRequest body);

    @GET("rooms/{id}")
    Call<RoomDto> getRoom(@Path("id") int roomId);

    @DELETE("rooms/{id}")
    Call<Void> deleteRoom(@Path("id") int roomId);

    @PATCH("rooms/{id}/control")
    Call<RoomDto> controlRoom(@Path("id") int roomId, @Body ControlRequest body);

    @POST("rooms/{id}/power")
    Call<RoomDto> setPower(@Path("id") int roomId, @Body PowerRequest body);

    @GET("lamps")
    Call<List<LampDto>> getLamps(@Query("free") boolean free);

    @PATCH("lamps/{id}")
    Call<LampDto> renameLamp(@Path("id") int lampId, @Body UpdateNameRequest body);

    @GET("sensors")
    Call<List<SensorDto>> getSensors(@Query("free") boolean free);

    @PATCH("sensors/{id}")
    Call<SensorDto> renameSensor(@Path("id") int sensorId, @Body UpdateNameRequest body);

    @GET("energy")
    Call<EnergyReportDto> getEnergy(@Query("from") String from,
                                    @Query("to") String to,
                                    @Query("bucket") String bucket);

    @PUT("rooms/{id}/lamps/{lampId}")
    Call<RoomDto> bindLamp(@Path("id") int roomId, @Path("lampId") int lampId);

    @DELETE("rooms/{id}/lamps/{lampId}")
    Call<RoomDto> unbindLamp(@Path("id") int roomId, @Path("lampId") int lampId);

    @PUT("rooms/{id}/sensor/{sensorId}")
    Call<RoomDto> bindSensor(@Path("id") int roomId, @Path("sensorId") int sensorId);

    @DELETE("rooms/{id}/sensor/{sensorId}")
    Call<RoomDto> unbindSensor(@Path("id") int roomId, @Path("sensorId") int sensorId);
}
