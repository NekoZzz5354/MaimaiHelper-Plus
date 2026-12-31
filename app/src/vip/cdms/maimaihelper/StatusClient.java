package vip.cdms.maimaihelper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * 舞萌 DX 服务器状态（数据来源 isMaiDown）。
 * GET https://mai.chongxi.us/api/bot —— 公开接口，无需鉴权。
 */
final class StatusClient {

    static final String ENDPOINT = "https://mai.chongxi.us/api/bot";

    static final class Service {
        String key = "";
        String name = "";
        String state = "";
        String stateText = "";
        String duration = "";
        Integer latency;
    }

    static final class Snapshot {
        String verdict = "nodata";
        String verdictText = "";
        String summary = "";
        String broadcast = "";
        String loadText = "";
        String volatilityText = "";
        int currentMs;
        int anomalyCount;
        int normalCount;
        long updatedAt;
        final List<Service> services = new ArrayList<>();
    }

    private StatusClient() {
    }

    static Snapshot fetch() throws Exception {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            conn.setConnectTimeout(6000);
            conn.setReadTimeout(12000);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("User-Agent",
                    "MaimaiHelper-Android/" + BuildInfo.VERSION_NAME);
            conn.setRequestProperty("Connection", "close");
            if (conn.getResponseCode() != HttpURLConnection.HTTP_OK) {
                throw new IllegalStateException("HTTP " + conn.getResponseCode());
            }
            StringBuilder body = new StringBuilder();
            InputStream in = conn.getInputStream();
            try {
                BufferedReader reader = new BufferedReader(
                        new InputStreamReader(in, StandardCharsets.UTF_8));
                String line;
                while ((line = reader.readLine()) != null) {
                    body.append(line);
                }
            } finally {
                try {
                    in.close();
                } catch (Exception ignored) {
                }
            }
            return parse(body.toString());
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    static Snapshot parse(String json) throws Exception {
        JSONObject root = new JSONObject(json);
        Snapshot snapshot = new Snapshot();
        snapshot.verdict = root.optString("verdict", "nodata");
        snapshot.verdictText = root.optString("verdict_text", "");
        snapshot.summary = root.optString("summary", "");
        JSONObject broadcast = root.optJSONObject("broadcast");
        if (broadcast != null) {
            snapshot.broadcast = broadcast.optString("msg", "");
        }
        JSONObject latency = root.optJSONObject("latency");
        if (latency != null) {
            snapshot.currentMs = latency.optInt("current_ms", 0);
            snapshot.loadText = latency.optString("load_text", "");
            snapshot.volatilityText = latency.optString("volatility_text", "");
        }
        JSONObject reports = root.optJSONObject("reports");
        if (reports != null) {
            snapshot.anomalyCount = reports.optInt("anomaly_count", 0);
            snapshot.normalCount = reports.optInt("normal_count", 0);
        }
        JSONArray services = root.optJSONArray("services");
        if (services != null) {
            for (int i = 0; i < services.length(); i++) {
                JSONObject item = services.optJSONObject(i);
                if (item == null) {
                    continue;
                }
                Service service = new Service();
                service.key = item.optString("key", "");
                service.name = item.optString("name", service.key);
                service.state = item.optString("state", "nodata");
                service.stateText = item.optString("state_text", "");
                service.duration = item.optString("duration_text", "");
                if (!item.isNull("latency")) {
                    service.latency = item.optInt("latency", 0);
                }
                snapshot.services.add(service);
            }
        }
        snapshot.updatedAt = System.currentTimeMillis();
        return snapshot;
    }
}
