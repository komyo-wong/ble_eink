package com.komyo.ble_eink;

import android.app.Application;

/** 启动时恢复语言偏好 Restore locale preference on process start */
public class BleEinkApp extends Application {
    @Override
    public void onCreate() {
        super.onCreate();
        LocaleHelper.applySaved(this);
    }
}
