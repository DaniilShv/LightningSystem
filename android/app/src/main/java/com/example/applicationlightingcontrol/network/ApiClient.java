package com.example.applicationlightingcontrol.network;

import com.example.applicationlightingcontrol.data.DeviceSettings;
import com.google.gson.FieldNamingPolicy;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.Request;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public final class ApiClient {

    private ApiClient() {
    }

    public static LightingApi create(DeviceSettings settings) {
        return create(settings.getBaseUrl(), settings.getApiKey());
    }

    /**
     * baseUrl должен быть уже приведён к виду http://host:port/api/v1/.
     */
    public static LightingApi create(String baseUrl, String apiKey) {
        Gson gson = new GsonBuilder()
                .setFieldNamingPolicy(FieldNamingPolicy.LOWER_CASE_WITH_UNDERSCORES)
                .create();

        OkHttpClient http = new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .addInterceptor(chain -> {
                    Request request = chain.request();
                    if (!apiKey.isEmpty()) {
                        request = request.newBuilder()
                                .header("X-API-Key", apiKey)
                                .build();
                    }
                    return chain.proceed(request);
                })
                .build();

        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(http)
                .addConverterFactory(GsonConverterFactory.create(gson))
                .build()
                .create(LightingApi.class);
    }
}
