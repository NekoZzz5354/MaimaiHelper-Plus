package vip.cdms.maimaihelper;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * 读取仓库根目录的 VERSION 文件并解析版本信息。
 *
 * <p>文件第一行为「版本号 versionCode」，之后每一行都是该版本的更新摘要，
 * 用于应用内「检查更新」展示。请求通过 jsDelivr 加速并始终附带时间戳，避免命中 CDN 缓存。
 */
final class UpdateChecker {
    static final String VERSION_URL =
            "https://cdn.jsdelivr.net/gh/NekoZzz5354/MaimaiHelper-Plus@main/VERSION";
    static final String REPO_URL = "https://github.com/NekoZzz5354/MaimaiHelper-Plus";

    private UpdateChecker() {
    }

    static final class Info {
        final String versionName;
        final long versionCode;
        final String notes;

        Info(String versionName, long versionCode, String notes) {
            this.versionName = versionName;
            this.versionCode = versionCode;
            this.notes = notes;
        }
    }

    static Info fetch() throws IOException {
        HttpURLConnection conn = null;
        try {
            URL url = new URL(VERSION_URL + "?t=" + System.currentTimeMillis());
            conn = (HttpURLConnection) url.openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(8000);
            conn.setUseCaches(false);
            conn.setRequestProperty("Cache-Control", "no-cache, no-store, max-age=0");
            conn.setRequestProperty("Pragma", "no-cache");
            conn.setRequestProperty("User-Agent", "MaimaiHelper-Plus-Updater");
            int code = conn.getResponseCode();
            if (code != HttpURLConnection.HTTP_OK) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream in = conn.getInputStream()) {
                return parse(new String(readAll(in), StandardCharsets.UTF_8));
            }
        } finally {
            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    static Info parse(String text) throws IOException {
        if (text == null) {
            throw new IOException("empty VERSION");
        }
        text = text.replace("\r\n", "\n").replace('\r', '\n');
        if (text.startsWith("\uFEFF")) {
            text = text.substring(1);
        }
        String[] lines = text.split("\n", -1);
        int first = 0;
        while (first < lines.length && lines[first].trim().isEmpty()) {
            first++;
        }
        if (first >= lines.length) {
            throw new IOException("empty VERSION");
        }
        String[] head = lines[first].trim().split("\\s+");
        if (head.length < 2) {
            throw new IOException("bad VERSION header");
        }
        String name = head[0];
        long versionCode;
        try {
            versionCode = Long.parseLong(head[1]);
        } catch (NumberFormatException e) {
            throw new IOException("bad versionCode", e);
        }
        StringBuilder notes = new StringBuilder();
        for (int i = first + 1; i < lines.length; i++) {
            if (notes.length() > 0 || !lines[i].trim().isEmpty()) {
                notes.append(lines[i]).append('\n');
            }
        }
        return new Info(name, versionCode, notes.toString().trim());
    }

    private static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }
}
