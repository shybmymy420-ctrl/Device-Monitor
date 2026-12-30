package com.example.devicemonitor;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;

public class SessionLog {

    private static final String PREFS = "kim_turbo_sessions";
    private static final String KEY_HISTORY = "history";
    private static final int MAX_ITEMS = 15;

    private String game = "Game Turbo";
    private long startMs = 0L;
    private int samples = 0;
    private long ramSum = 0L;

    private int minRam = Integer.MAX_VALUE;
    private int maxRam = -1;

    private int minFps = Integer.MAX_VALUE;
    private int maxFps = -1;

    private int maxTemp = Integer.MIN_VALUE;
    private int lastTemp = -1;
    private long lastThermalDropMs = 0L;
    private int thermalDrops = 0;

    private int startBattery = -1;
    private int lastBattery = -1;

    private int maxCpu = -1;
    private int maxGpu = -1;

    private int bestPing = Integer.MAX_VALUE;
    private int worstPing = -1;
    private int lastPing = -1;
    private long lastPingSpikeMs = 0L;
    private int pingSpikes = 0;

    public void start(String gameName) {
        game = (gameName == null || gameName.trim().isEmpty()) ? "Game Turbo" : gameName.trim();
        startMs = System.currentTimeMillis();
        samples = 0;
        ramSum = 0L;

        minRam = Integer.MAX_VALUE;
        maxRam = -1;

        minFps = Integer.MAX_VALUE;
        maxFps = -1;

        maxTemp = Integer.MIN_VALUE;
        lastTemp = -1;
        lastThermalDropMs = 0L;
        thermalDrops = 0;

        startBattery = -1;
        lastBattery = -1;

        maxCpu = -1;
        maxGpu = -1;

        bestPing = Integer.MAX_VALUE;
        worstPing = -1;
        lastPing = -1;
        lastPingSpikeMs = 0L;
        pingSpikes = 0;
    }

    public boolean isActive() {
        return startMs > 0L;
    }

    public void recordSample(int ramPercent, int tempC, int batteryPercent, int cpuPercent, int gpuPercent, int fps, int pingMs) {
        if (!isActive()) return;
        long now = System.currentTimeMillis();
        samples++;

        int clampedRam = Math.max(0, Math.min(100, ramPercent));
        ramSum += clampedRam;
        if (clampedRam < minRam) minRam = clampedRam;
        if (clampedRam > maxRam) maxRam = clampedRam;

        if (fps > 0) {
            if (fps < minFps) minFps = fps;
            if (fps > maxFps) maxFps = fps;
        }

        if (tempC > 0) {
            if (tempC > maxTemp) maxTemp = tempC;
            boolean highTemp = tempC >= 42;
            boolean suddenJump = lastTemp > 0 && (tempC - lastTemp) >= 3;
            if ((highTemp || suddenJump) && (now - lastThermalDropMs) >= 15000L) {
                thermalDrops++;
                lastThermalDropMs = now;
            }
            lastTemp = tempC;
        }

        if (batteryPercent >= 0) {
            if (startBattery < 0) startBattery = batteryPercent;
            lastBattery = batteryPercent;
        }

        if (cpuPercent >= 0 && cpuPercent > maxCpu) {
            maxCpu = Math.min(100, cpuPercent);
        }

        if (gpuPercent >= 0 && gpuPercent > maxGpu) {
            maxGpu = Math.min(100, gpuPercent);
        }

        if (pingMs > 0) {
            if (pingMs < bestPing) bestPing = pingMs;
            if (pingMs > worstPing) worstPing = pingMs;
            boolean highPing = pingMs >= 150;
            boolean pingJump = lastPing > 0 && pingMs >= lastPing * 2 && (pingMs - lastPing) >= 60;
            if ((highPing || pingJump) && (now - lastPingSpikeMs) >= 10000L) {
                pingSpikes++;
                lastPingSpikeMs = now;
            }
            lastPing = pingMs;
        }
    }

    public Summary finishAndSave(Context context) {
        if (!isActive()) return null;
        long durationSec = Math.max(1L, (System.currentTimeMillis() - startMs) / 1000L);
        int avgRam = samples > 0 ? (int) (ramSum / samples) : 0;

        Summary summary = new Summary(
                game,
                durationSec,
                avgRam,
                minRam == Integer.MAX_VALUE ? -1 : minRam,
                maxRam,
                minFps == Integer.MAX_VALUE ? -1 : minFps,
                maxFps,
                maxTemp == Integer.MIN_VALUE ? -1 : maxTemp,
                startBattery,
                lastBattery,
                maxCpu,
                maxGpu,
                bestPing == Integer.MAX_VALUE ? -1 : bestPing,
                worstPing,
                thermalDrops,
                pingSpikes,
                System.currentTimeMillis()
        );
        save(context, summary);
        startMs = 0L;
        return summary;
    }

    private void save(Context context, Summary s) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        JSONArray arr;
        try {
            arr = new JSONArray(prefs.getString(KEY_HISTORY, "[]"));
        } catch (JSONException e) {
            arr = new JSONArray();
        }

        JSONArray next = new JSONArray();
        next.put(s.toJson());
        for (int i = 0; i < arr.length() && next.length() < MAX_ITEMS; i++) {
            next.put(arr.opt(i));
        }
        prefs.edit().putString(KEY_HISTORY, next.toString()).apply();
    }

    public static String formatDuration(long sec) {
        long h = sec / 3600;
        long m = (sec % 3600) / 60;
        long s = sec % 60;
        if (h > 0) return String.format(Locale.US, "%dh %02dm", h, m);
        if (m > 0) return String.format(Locale.US, "%dm %02ds", m, s);
        return s + "s";
    }

    public static class Summary {
        public final String game;
        public final long durationSec;
        public final int avgRam;
        public final int minRam;
        public final int maxRam;
        public final int minFps;
        public final int maxFps;
        public final int maxTemp;
        public final int startBattery;
        public final int endBattery;
        public final int maxCpu;
        public final int maxGpu;
        public final int bestPing;
        public final int worstPing;
        public final int thermalDrops;
        public final int pingSpikes;
        public final long endedAt;

        public Summary(String game, long durationSec, int avgRam, int minRam, int maxRam,
                       int minFps, int maxFps, int maxTemp, int startBattery, int endBattery,
                       int maxCpu, int maxGpu, int bestPing, int worstPing,
                       int thermalDrops, int pingSpikes, long endedAt) {
            this.game = game;
            this.durationSec = durationSec;
            this.avgRam = avgRam;
            this.minRam = minRam;
            this.maxRam = maxRam;
            this.minFps = minFps;
            this.maxFps = maxFps;
            this.maxTemp = maxTemp;
            this.startBattery = startBattery;
            this.endBattery = endBattery;
            this.maxCpu = maxCpu;
            this.maxGpu = maxGpu;
            this.bestPing = bestPing;
            this.worstPing = worstPing;
            this.thermalDrops = thermalDrops;
            this.pingSpikes = pingSpikes;
            this.endedAt = endedAt;
        }

        public JSONObject toJson() {
            JSONObject o = new JSONObject();
            try {
                o.put("game", game);
                o.put("durationSec", durationSec);
                o.put("avgRam", avgRam);
                o.put("minRam", minRam);
                o.put("maxRam", maxRam);
                o.put("minFps", minFps);
                o.put("maxFps", maxFps);
                o.put("maxTemp", maxTemp);
                o.put("startBattery", startBattery);
                o.put("endBattery", endBattery);
                o.put("maxCpu", maxCpu);
                o.put("maxGpu", maxGpu);
                o.put("bestPing", bestPing);
                o.put("worstPing", worstPing);
                o.put("thermalDrops", thermalDrops);
                o.put("pingSpikes", pingSpikes);
                o.put("endedAt", endedAt);
            } catch (JSONException ignored) {
            }
            return o;
        }

        public String toSummaryText() {
            String fpsStr = (maxFps > 0 && minFps > 0)
                    ? "أقصى " + maxFps + " / أقل " + minFps + " FPS"
                    : "FPS: --";
            String ramStr = (maxRam >= 0 && minRam >= 0)
                    ? "أقصى " + maxRam + "% / أقل " + minRam + "%"
                    : "RAM: --";
            String tempStr = maxTemp > 0 ? maxTemp + "°C" : "--";
            String batStr = (startBattery >= 0 && endBattery >= 0)
                    ? startBattery + "% → " + endBattery + "%"
                    : "--";
            String cpuStr = maxCpu >= 0 ? maxCpu + "%" : "--";
            String gpuStr = maxGpu >= 0 ? maxGpu + "%" : "--";
            String pingStr = (bestPing > 0 && worstPing > 0)
                    ? bestPing + " / " + worstPing + " ms"
                    : "--";

            return game + " • " + formatDuration(durationSec)
                    + "\n" + fpsStr
                    + "\nRAM: " + ramStr + " (متوسط " + avgRam + "%)"
                    + "\nالحرارة القصوى: " + tempStr + " | البطارية: " + batStr
                    + "\nأقصى CPU: " + cpuStr + " | أقصى GPU: " + gpuStr
                    + "\nالبنق: " + pingStr + " | Drops: " + thermalDrops + " | Spikes: " + pingSpikes;
        }
    }
}
