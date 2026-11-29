package com.slimene.easypark.model;

import com.slimene.easypark.BuildConfig;

public class AppConfig {
    public static final String GEMINI_API_KEY = BuildConfig.GOOGLE_API_KEY;
    public static final int GRACE_PERIOD_MINUTES = 0;
    public static final int MAX_RESERVATION_MINUTES = 15;
    public static final int MIN_PARKING_MINUTES = 3;
}
