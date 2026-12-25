package com.example.app;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.provider.Settings;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;
import android.speech.tts.Voice;

import com.getcapacitor.JSArray;
import com.getcapacitor.JSObject;
import com.getcapacitor.Plugin;
import com.getcapacitor.PluginCall;
import com.getcapacitor.PluginMethod;
import com.getcapacitor.annotation.CapacitorPlugin;

import org.json.JSONException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

@CapacitorPlugin(name = "NativeTts")
public class NativeTtsPlugin extends Plugin {

    private TextToSpeech tts;
    private boolean ready = false;
    private boolean initFailed = false;
    private final List<Runnable> pending = new ArrayList<>();

    private float rate = 1f;
    private float pitch = 1f;
    private String voiceName = "";

    // Antrean segmen: [teks, tag BCP-47]
    private final ArrayDeque<String[]> queue = new ArrayDeque<>();
    private boolean speaking = false;
    private String currentUtt = "";

    @Override
    public void load() {
        tts = new TextToSpeech(getContext(), status -> {
            ready = status == TextToSpeech.SUCCESS;
            initFailed = !ready;
            if (ready) tts.setOnUtteranceProgressListener(progress);
            List<Runnable> run = new ArrayList<>(pending);
            pending.clear();
            for (Runnable r : run) r.run();
        });
    }

    @Override
    protected void handleOnDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
    }

    // Jalankan aksi setelah mesin TTS siap (di UI thread), atau tolak jika gagal dimuat
    private void withTts(PluginCall call, Runnable action) {
        if (initFailed) {
            call.reject("Mesin TTS perangkat gagal dimuat");
            return;
        }
        Runnable wrapped = () -> getActivity().runOnUiThread(action);
        if (ready) wrapped.run();
        else pending.add(wrapped);
    }

    // ---------- Bicara ----------

    @PluginMethod
    public void speak(PluginCall call) {
        org.json.JSONArray segs = call.getArray("segments");
        if (segs == null || segs.length() == 0) {
            call.resolve();
            return;
        }

        final List<String[]> items = new ArrayList<>();
        try {
            for (int i = 0; i < segs.length(); i++) {
                org.json.JSONObject s = segs.getJSONObject(i);
                String text = s.optString("text", "");
                if (!text.trim().isEmpty()) {
                    items.add(new String[]{ text, s.optString("lang", "id-ID") });
                }
            }
        } catch (JSONException e) {
            call.reject("Format segmen salah: " + e.getMessage());
            return;
        }

        Double r = call.getDouble("rate", 1.0);
        Double p = call.getDouble("pitch", 1.0);
        String vn = call.getString("voiceName", "");
        rate = r == null ? 1f : r.floatValue();
        pitch = p == null ? 1f : p.floatValue();
        voiceName = vn == null ? "" : vn;

        withTts(call, () -> {
            // Hentikan bacaan sebelumnya tanpa mengirim event "stopped"
            queue.clear();
            currentUtt = "";
            speaking = false;
            tts.stop();

            queue.addAll(items);
            playNext();
            call.resolve();
        });
    }

    private void playNext() {
        String[] item = queue.pollFirst();
        if (item == null) {
            speaking = false;
            emitState("done", null);
            return;
        }

        Locale loc = Locale.forLanguageTag(item[1]);
        int avail = tts.isLanguageAvailable(loc);
        if (avail < TextToSpeech.LANG_AVAILABLE) {
            queue.clear();
            speaking = false;
            if (avail == TextToSpeech.LANG_MISSING_DATA) {
                emitState("missing_data", "Suara " + item[1] + " belum terpasang. Tekan \"Unduh Data Suara\" di Pengaturan Voice.");
            } else {
                emitState("error", "Bahasa " + item[1] + " tidak didukung mesin TTS di HP ini.");
            }
            return;
        }

        tts.setSpeechRate(rate);
        tts.setPitch(pitch);
        Voice chosen = findVoice(voiceName, loc);
        if (chosen != null) tts.setVoice(chosen);
        else tts.setLanguage(loc);

        currentUtt = "utt" + System.nanoTime();
        speaking = true;
        tts.speak(item[0], TextToSpeech.QUEUE_FLUSH, null, currentUtt);
    }

    private Voice findVoice(String name, Locale loc) {
        if (name == null || name.isEmpty() || tts.getVoices() == null) return null;
        for (Voice v : tts.getVoices()) {
            if (v.getName().equals(name) && v.getLocale().getLanguage().equals(loc.getLanguage())) {
                return v;
            }
        }
        return null;
    }

    @PluginMethod
    public void stop(PluginCall call) {
        getActivity().runOnUiThread(() -> {
            boolean wasActive = speaking || !queue.isEmpty();
            queue.clear();
            currentUtt = "";
            speaking = false;
            if (tts != null) tts.stop();
            if (wasActive) emitState("stopped", null);
            call.resolve();
        });
    }

    private final UtteranceProgressListener progress = new UtteranceProgressListener() {
        @Override
        public void onStart(String utteranceId) {
            getActivity().runOnUiThread(() -> {
                if (utteranceId.equals(currentUtt)) emitState("start", null);
            });
        }

        @Override
        public void onDone(String utteranceId) {
            getActivity().runOnUiThread(() -> {
                if (utteranceId.equals(currentUtt)) playNext();
            });
        }

        @Override
        public void onError(String utteranceId) {
            getActivity().runOnUiThread(() -> {
                if (utteranceId.equals(currentUtt)) playNext();
            });
        }

        @Override
        public void onRangeStart(String utteranceId, int start, int end, int frame) {
            getActivity().runOnUiThread(() -> {
                if (!utteranceId.equals(currentUtt)) return;
                JSObject o = new JSObject();
                o.put("charIndex", start);
                notifyListeners("ttsBoundary", o);
            });
        }
    };

    private void emitState(String state, String message) {
        JSObject o = new JSObject();
        o.put("state", state);
        if (message != null) o.put("message", message);
        notifyListeners("ttsState", o);
    }

    // ---------- Status & pengaturan ----------

    @PluginMethod
    public void checkLanguages(PluginCall call) {
        withTts(call, () -> {
            JSObject res = new JSObject();
            res.put("idAvailable", isAvailable(new Locale("id", "ID")));
            res.put("enAvailable", isAvailable(Locale.US));
            res.put("arAvailable", isAvailable(new Locale("ar", "SA")));
            res.put("defaultEngine", tts.getDefaultEngine());
            res.put("googleInstalled", hasEngine("com.google.android.tts"));
            res.put("voices", voicesArray());
            call.resolve(res);
        });
    }

    private boolean isAvailable(Locale loc) {
        return tts.isLanguageAvailable(loc) >= TextToSpeech.LANG_AVAILABLE;
    }

    private boolean hasEngine(String pkg) {
        for (TextToSpeech.EngineInfo e : tts.getEngines()) {
            if (e.name.equals(pkg)) return true;
        }
        return false;
    }

    private JSArray voicesArray() {
        JSArray arr = new JSArray();
        if (tts.getVoices() == null) return arr;
        for (Voice v : tts.getVoices()) {
            String fam = v.getLocale().getLanguage();
            if (fam.equals("in")) fam = "id";
            if (!(fam.equals("id") || fam.equals("en") || fam.equals("ar"))) continue;
            JSObject o = new JSObject();
            o.put("name", v.getName());
            o.put("lang", fam);
            o.put("locale", v.getLocale().toLanguageTag());
            o.put("offline", !v.isNetworkConnectionRequired());
            arr.put(o);
        }
        return arr;
    }

    @PluginMethod
    public void openInstallVoice(PluginCall call) {
        try {
            getActivity().startActivity(new Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA));
            call.resolve();
        } catch (ActivityNotFoundException e) {
            call.reject("Layar unduh suara tidak tersedia di HP ini");
        }
    }

    @PluginMethod
    public void openTtsSettings(PluginCall call) {
        try {
            getActivity().startActivity(new Intent("com.android.settings.TTS_SETTINGS"));
        } catch (ActivityNotFoundException e) {
            getActivity().startActivity(new Intent(Settings.ACTION_SETTINGS));
        }
        call.resolve();
    }
}
