package com.example.app;

import android.view.Window;

import androidx.core.view.WindowInsetsControllerCompat;

import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

@CapacitorPlugin(name = "SystemBars")
public class SystemBarsPlugin extends Plugin {

    @PluginMethod
    public void setBarTheme(PluginCall call) {
        boolean lightStatus = Boolean.TRUE.equals(call.getBoolean("lightStatus", false));
        boolean lightNav = Boolean.TRUE.equals(call.getBoolean("lightNav", false));
        getActivity().runOnUiThread(() -> {
            Window w = getActivity().getWindow();
            WindowInsetsControllerCompat c = new WindowInsetsControllerCompat(w, w.getDecorView());
            c.setAppearanceLightStatusBars(lightStatus);
            c.setAppearanceLightNavigationBars(lightNav);
        });
        call.resolve();
    }
}
