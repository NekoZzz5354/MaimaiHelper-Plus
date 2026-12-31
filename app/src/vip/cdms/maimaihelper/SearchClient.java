package vip.cdms.maimaihelper;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;

import com.google.android.gms.tasks.Task;
import com.google.android.gms.tasks.Tasks;
import com.google.firebase.components.ComponentRegistrar;
import com.google.mlkit.common.internal.CommonComponentRegistrar;
import com.google.mlkit.common.sdkinternal.MlKitContext;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.common.internal.VisionCommonRegistrar;
import com.google.mlkit.vision.text.Text;
import com.google.mlkit.vision.text.TextRecognition;
import com.google.mlkit.vision.text.TextRecognizer;
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions;
import com.google.mlkit.vision.text.internal.TextRegistrar;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 舞萌 DX 曲库搜索与截图识别。
 *
 * <p>曲库来自落雪查分器（lxns.net）的公开歌曲 / 别名接口，结果缓存在应用私有目录；
 * 截图识别使用 ML Kit 中文离线 OCR 读取截图文案，再在本机按曲名 / 别名模糊匹配曲库。</p>
 */
final class SearchClient {

    static final String SONG_LIST_URL = "https://maimai.lxns.net/api/v0/maimai/song/list?all=true&notes=true";
    static final String ALIAS_LIST_URL = "https://maimai.lxns.net/api/v0/maimai/alias/list";
    /** OCR 识别结果与曲名 / 别名的最低相似度，低于该值不收录。 */
    private static final double MATCH_THRESHOLD = 0.62;

    private static final String SONGS_FILE = "search_songs.json";
    private static final String ALIAS_FILE = "search_aliases.json";
    private static final long CACHE_TTL = 3L * 24L * 3600L * 1000L;
    /** 页面上最多展示的条目数。 */
    static final int MAX_RESULTS = 80;

    private SearchClient() {
    }

    // ------------------------------------------------------------ 数据结构

    static final class Chart {
        String type = "standard";
        int difficulty;
        String level = "";
        double levelValue = Double.NaN;
        String designer = "-";
        int noteCount;
        int tap;
        int hold;
        int slide;
        int touch;
        int breakCount;
        /** 宴会场谱面的专属汉字标记（如 協 / 狂），普通谱面为空。 */
        String kanji = "";
        /** 宴会场谱子的副标题说明，普通谱面为空。 */
        String description = "";
        boolean buddy;
    }

    static final class Song {
        int id;
        String title = "";
        String artist = "";
        String genre = "";
        String version = "";
        int bpm;
        String cover = "";
        final List<String> aliases = new ArrayList<>();
        final List<Chart> charts = new ArrayList<>();
    }

    static final class Library {
        final List<Song> songs = new ArrayList<>();
        final Map<Integer, String> versions = new HashMap<>();
        long fetchedAt;
    }

    static final class Match {
        Song song;
        List<Chart> charts;
        int score;
    }

    // ------------------------------------------------------------ 曲库加载

    /**
     * 读取曲库：优先用未过期的本地缓存；过期或缺失时联网更新。
     * 联网失败但存在旧缓存时退回旧缓存，保证离线仍可查歌。
     */
    static Library loadLibrary(Context ctx, boolean force) throws Exception {
        File songsFile = new File(ctx.getFilesDir(), SONGS_FILE);
        File aliasFile = new File(ctx.getFilesDir(), ALIAS_FILE);
        Library cached = null;
        if (songsFile.isFile() && songsFile.length() > 0) {
            try {
                String aliasJson = aliasFile.isFile() ? readFile(aliasFile) : null;
                cached = parseLibrary(readFile(songsFile), aliasJson, songsFile.lastModified());
            } catch (Throwable ignored) {
                cached = null;
            }
        }
        if (cached != null && !cached.songs.isEmpty() && !force
                && System.currentTimeMillis() - cached.fetchedAt < CACHE_TTL) {
            return cached;
        }
        try {
            String songsJson = httpGet(SONG_LIST_URL);
            String aliasJson = null;
            try {
                aliasJson = httpGet(ALIAS_LIST_URL);
            } catch (Throwable ignored) {
                // 别名接口失败不影响曲库本身
            }
            Library fresh = parseLibrary(songsJson, aliasJson, System.currentTimeMillis());
            if (fresh.songs.isEmpty()) {
                throw new IOException("empty song list");
            }
            writeFile(songsFile, songsJson);
            if (aliasJson != null) {
                writeFile(aliasFile, aliasJson);
            }
            return fresh;
        } catch (Exception e) {
            if (cached != null && !cached.songs.isEmpty()) {
                return cached;
            }
            throw e;
        }
    }

    static Library parseLibrary(String songsJson, String aliasJson, long fetchedAt) throws Exception {
        Library lib = new Library();
        lib.fetchedAt = fetchedAt;
        JSONObject root = new JSONObject(songsJson);

        JSONArray versions = root.optJSONArray("versions");
        if (versions != null) {
            for (int i = 0; i < versions.length(); i++) {
                JSONObject v = versions.optJSONObject(i);
                if (v == null) {
                    continue;
                }
                String name = firstNonEmpty(strOf(v, "name"), strOf(v, "version"),
                        strOf(v, "version_name"), strOf(v, "title"));
                int vid = optIntAny(v, "id", Integer.MIN_VALUE);
                if (vid != Integer.MIN_VALUE && !name.isEmpty()) {
                    lib.versions.put(vid, name);
                }
            }
        }

        Map<Integer, Song> byId = new LinkedHashMap<>();
        JSONArray songs = root.optJSONArray("songs");
        if (songs != null) {
            for (int i = 0; i < songs.length(); i++) {
                JSONObject o = songs.optJSONObject(i);
                if (o == null) {
                    continue;
                }
                Song s = parseSong(o, lib.versions);
                if (s != null) {
                    mergeSong(byId, s);
                }
            }
        } else if (root.has("id")) {
            Song s = parseSong(root, lib.versions);
            if (s != null) {
                mergeSong(byId, s);
            }
        }
        lib.songs.addAll(byId.values());

        if (aliasJson != null && !aliasJson.isEmpty()) {
            try {
                JSONArray list = new JSONObject(aliasJson).optJSONArray("aliases");
                if (list != null) {
                    for (int i = 0; i < list.length(); i++) {
                        JSONObject o = list.optJSONObject(i);
                        if (o == null) {
                            continue;
                        }
                        Song s = byId.get(optIntAny(o, "song_id", -1));
                        JSONArray arr = o.optJSONArray("aliases");
                        if (s == null || arr == null) {
                            continue;
                        }
                        for (int j = 0; j < arr.length(); j++) {
                            String alias = arr.optString(j, "");
                            if (!alias.isEmpty() && !s.aliases.contains(alias)) {
                                s.aliases.add(alias);
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
                // 别名解析失败只影响别名搜索
            }
        }

        Collections.sort(lib.songs, new Comparator<Song>() {
            @Override
            public int compare(Song a, Song b) {
                return Integer.compare(a.id, b.id);
            }
        });
        return lib;
    }

    private static void mergeSong(Map<Integer, Song> byId, Song s) {
        Song exist = byId.get(s.id);
        if (exist == null) {
            byId.put(s.id, s);
            return;
        }
        if (exist.title.isEmpty()) {
            exist.title = s.title;
        }
        if (exist.artist.isEmpty()) {
            exist.artist = s.artist;
        }
        if (exist.genre.isEmpty()) {
            exist.genre = s.genre;
        }
        if (exist.version.isEmpty()) {
            exist.version = s.version;
        }
        if (exist.bpm == 0) {
            exist.bpm = s.bpm;
        }
        for (Chart c : s.charts) {
            boolean dup = false;
            for (Chart e : exist.charts) {
                if (e.type.equals(c.type) && e.difficulty == c.difficulty) {
                    dup = true;
                    break;
                }
            }
            if (!dup) {
                exist.charts.add(c);
            }
        }
    }

    private static Song parseSong(JSONObject o, Map<Integer, String> versions) {
        int id = optIntAny(o, "id", -1);
        if (id < 0) {
            return null;
        }
        Song s = new Song();
        s.id = id;
        JSONObject basic = o.optJSONObject("basic_info");
        s.title = firstNonEmpty(strOf(o, "title"), strOf(basic, "title"));
        s.artist = firstNonEmpty(strOf(o, "artist"), strOf(basic, "artist"));
        s.genre = firstNonEmpty(strOf(o, "genre"), strOf(basic, "genre"));
        s.bpm = optIntFrom(o, basic, "bpm");
        s.cover = firstNonEmpty(strOf(o, "cover"), strOf(basic, "cover"));

        String from = firstNonEmpty(strOf(o, "from"), strOf(basic, "from"));
        if (!from.isEmpty()) {
            s.version = from;
        } else {
            Object ver = o.has("version") ? o.opt("version")
                    : (basic != null ? basic.opt("version") : null);
            if (ver instanceof Number) {
                String name = versions.get(((Number) ver).intValue());
                s.version = name != null ? name : "";
            } else if (ver != null && !"null".equals(String.valueOf(ver))) {
                s.version = String.valueOf(ver);
            }
        }

        JSONObject diffs = o.optJSONObject("difficulties");
        if (diffs != null) {
            parseDiffArray(diffs.optJSONArray("standard"), "standard", s);
            parseDiffArray(diffs.optJSONArray("dx"), "dx", s);
            parseDiffArray(diffs.optJSONArray("utage"), "utage", s);
        }
        if (s.charts.isEmpty()) {
            parseLegacyCharts(o, s);
        }
        return s;
    }

    private static void parseDiffArray(JSONArray arr, String type, Song s) {
        if (arr == null) {
            return;
        }
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) {
                continue;
            }
            Chart c = new Chart();
            c.type = type;
            c.difficulty = parseDifficulty(o.opt("difficulty"), i);
            c.level = strOf(o, "level");
            Object lv = o.opt("level_value");
            if (lv != null && !o.isNull("level_value")) {
                try {
                    c.levelValue = Double.parseDouble(String.valueOf(lv));
                } catch (Throwable ignored) {
                }
            }
            c.designer = firstNonEmpty(strOf(o, "note_designer"), strOf(o, "charter"),
                    strOf(o, "designer"));
            if (c.designer.isEmpty()) {
                c.designer = "-";
            }
            c.kanji = strOf(o, "kanji");
            c.description = strOf(o, "description");
            c.buddy = o.optBoolean("is_buddy", false);
            JSONObject notes = o.optJSONObject("notes");
            if (notes != null) {
                c.tap = optIntAny(notes, "tap", 0);
                c.hold = optIntAny(notes, "hold", 0);
                c.slide = optIntAny(notes, "slide", 0);
                c.touch = optIntAny(notes, "touch", 0);
                c.breakCount = optIntAny(notes, "break", 0);
                int total = optIntAny(notes, "total", 0);
                if (total <= 0) {
                    total = c.tap + c.hold + c.slide + c.touch + c.breakCount;
                }
                c.noteCount = total;
            } else {
                JSONArray na = o.optJSONArray("notes");
                if (na != null) {
                    applyNoteArray(c, na);
                }
            }
            s.charts.add(c);
        }
    }

    private static void parseLegacyCharts(JSONObject o, Song s) {
        JSONArray charts = o.optJSONArray("charts");
        if (charts == null) {
            return;
        }
        String t = strOf(o, "type");
        String type = "DX".equalsIgnoreCase(t) ? "dx" : "standard";
        JSONArray ds = o.optJSONArray("ds");
        JSONArray levels = o.optJSONArray("level");
        for (int i = 0; i < charts.length(); i++) {
            JSONObject co = charts.optJSONObject(i);
            Chart c = new Chart();
            c.type = type;
            c.difficulty = i;
            if (levels != null && i < levels.length()) {
                c.level = levels.optString(i, "");
            }
            if (ds != null && i < ds.length()) {
                try {
                    c.levelValue = ds.optDouble(i, Double.NaN);
                } catch (Throwable ignored) {
                }
            }
            if (co != null) {
                c.designer = firstNonEmpty(strOf(co, "charter"), strOf(co, "note_designer"),
                        strOf(co, "designer"));
                JSONArray na = co.optJSONArray("notes");
                if (na != null) {
                    applyNoteArray(c, na);
                }
            }
            if (c.designer.isEmpty()) {
                c.designer = "-";
            }
            s.charts.add(c);
        }
    }

    private static int parseDifficulty(Object d, int fallback) {
        if (d instanceof Number) {
            return ((Number) d).intValue();
        }
        if (d != null) {
            String s = String.valueOf(d).trim().toLowerCase(Locale.ROOT);
            if ("basic".equals(s)) {
                return 0;
            }
            if ("advanced".equals(s)) {
                return 1;
            }
            if ("expert".equals(s)) {
                return 2;
            }
            if ("master".equals(s)) {
                return 3;
            }
            if ("remaster".equals(s) || "re:master".equals(s)) {
                return 4;
            }
            try {
                return Integer.parseInt(s);
            } catch (Throwable ignored) {
            }
        }
        return fallback;
    }

    // ------------------------------------------------------------ 搜索

    /** 归一化：全角转半角、小写、去掉所有空白，方便中英日文与带空格曲名匹配。 */
    static String normalize(String s) {
        if (s == null) {
            return "";
        }
        String n = Normalizer.normalize(s, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT).trim();
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char ch = n.charAt(i);
            if (!Character.isWhitespace(ch)) {
                sb.append(ch);
            }
        }
        return sb.toString();
    }

    static String formatConstant(double value) {
        if (Double.isNaN(value) || value <= 0) {
            return "";
        }
        return String.format(Locale.US, "%.1f", value);
    }

    /**
     * 按歌名 / 别名 / 曲师 / 谱师 / 定数 / BPM / 歌曲 ID 搜索。
     * 支持输入如 "14.7"（按谱面定数贴近匹配）、"14+"（按等级串匹配）。
     */
    static List<Match> search(Library lib, String query) {
        List<Match> out = new ArrayList<>();
        if (lib == null) {
            return out;
        }
        String q = normalize(query);
        if (q.isEmpty()) {
            return out;
        }
        boolean numeric = q.matches("\\d+");
        boolean decimal = q.matches("\\d+\\.\\d+");
        double numberValue = Double.NaN;
        if (decimal) {
            try {
                numberValue = Double.parseDouble(q);
            } catch (Throwable ignored) {
            }
        }
        for (Song song : lib.songs) {
            int score = 0;
            String title = normalize(song.title);
            if (numeric) {
                String id = String.valueOf(song.id);
                if (id.equals(q)) {
                    score = Math.max(score, 100);
                } else if (id.startsWith(q)) {
                    score = Math.max(score, 65);
                }
            }
            if (!title.isEmpty()) {
                if (title.equals(q)) {
                    score = Math.max(score, 90);
                } else if (title.startsWith(q)) {
                    score = Math.max(score, 78);
                } else if (title.contains(q)) {
                    score = Math.max(score, 58);
                }
            }
            for (String alias : song.aliases) {
                String na = normalize(alias);
                if (na.isEmpty()) {
                    continue;
                }
                if (na.equals(q)) {
                    score = Math.max(score, 86);
                } else if (na.contains(q)) {
                    score = Math.max(score, 52);
                }
            }
            String artist = normalize(song.artist);
            if (!artist.isEmpty() && artist.contains(q)) {
                score = Math.max(score, 40);
            }
            String genre = normalize(song.genre);
            if (!genre.isEmpty() && genre.contains(q)) {
                score = Math.max(score, 32);
            }
            String version = normalize(song.version);
            if (!version.isEmpty() && version.contains(q)) {
                score = Math.max(score, 28);
            }
            if (song.bpm > 0 && String.valueOf(song.bpm).equals(q)) {
                score = Math.max(score, 42);
            }

            boolean songLevelHit = score > 0;
            List<Chart> chartHits = new ArrayList<>();
            for (Chart c : song.charts) {
                if (chartMatches(c, q, numeric, decimal, numberValue)) {
                    chartHits.add(c);
                }
            }
            if (!chartHits.isEmpty()) {
                score = Math.max(score, 44 + Math.min(chartHits.size(), 4));
            }
            if (score <= 0) {
                continue;
            }
            Match m = new Match();
            m.song = song;
            m.score = score;
            m.charts = songLevelHit ? song.charts : chartHits;
            out.add(m);
        }
        Collections.sort(out, new Comparator<Match>() {
            @Override
            public int compare(Match a, Match b) {
                if (a.score != b.score) {
                    return Integer.compare(b.score, a.score);
                }
                int byTitle = normalize(a.song.title).compareTo(normalize(b.song.title));
                if (byTitle != 0) {
                    return byTitle;
                }
                return Integer.compare(a.song.id, b.song.id);
            }
        });
        return out;
    }

    private static boolean chartMatches(Chart c, String q, boolean numeric,
                                        boolean decimal, double value) {
        String designer = normalize(c.designer);
        if (!designer.isEmpty() && designer.contains(q)) {
            return true;
        }
        String level = normalize(c.level);
        if (!level.isEmpty() && level.equals(q)) {
            return true;
        }
        if (!Double.isNaN(c.levelValue)) {
            if (decimal && !Double.isNaN(value)) {
                if (Math.abs(c.levelValue - value) < 0.06) {
                    return true;
                }
            } else if (numeric) {
                int v = Integer.parseInt(q);
                if ((int) Math.floor(c.levelValue) == v) {
                    return true;
                }
                if (level.equals(v + "+")) {
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------ 截图识别（本机离线 OCR）

    /**
     * 用 ML Kit 中文离线 OCR 读取截图文案，再按曲名 / 别名模糊匹配曲库。
     * 全程在本机完成，不依赖外部识图接口。
     */
    static List<Song> recognizeImage(Context ctx, byte[] image, Library lib) throws Exception {
        if (ctx == null) {
            throw new IOException("missing context");
        }
        Context app = ctx.getApplicationContext() != null ? ctx.getApplicationContext() : ctx;
        Library library = lib != null ? lib : loadLibrary(app, false);
        initMlKit(app);
        Bitmap bmp = decodeForOcr(app, image);
        if (bmp == null) {
            return new ArrayList<>();
        }
        TextRecognizer recognizer = TextRecognition.getClient(
                new ChineseTextRecognizerOptions.Builder().build());
        try {
            InputImage input = InputImage.fromBitmap(bmp, 0);
            Task<Text> task = recognizer.process(input);
            Text text = Tasks.await(task, 90, TimeUnit.SECONDS);
            List<String> segments = collectOcrSegments(text);
            return matchSongs(library, segments);
        } finally {
            try {
                recognizer.close();
            } catch (Throwable ignored) {
            }
            try {
                bmp.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void initMlKit(Context app) {
        MlKitContext.initializeIfNeeded(app, Arrays.<ComponentRegistrar>asList(
                new CommonComponentRegistrar(),
                new VisionCommonRegistrar(),
                new TextRegistrar()));
    }

    /** 解码图片：限制长边尺寸，并按 EXIF 方向摆正，避免拍照图片侧躺导致 OCR 失败。 */
    private static Bitmap decodeForOcr(Context ctx, byte[] image) throws IOException {
        if (image == null || image.length == 0) {
            throw new IOException("empty image");
        }
        String suffix = ".img";
        if (image.length >= 2 && (image[0] & 0xFF) == 0xFF && (image[1] & 0xFF) == 0xD8) {
            suffix = ".jpg";
        } else if (image.length >= 4 && (image[0] & 0xFF) == 0x89
                && image[1] == 'P' && image[2] == 'N' && image[3] == 'G') {
            suffix = ".png";
        }
        File tmp = new File(ctx.getCacheDir(), "ocr_input_" + System.nanoTime() + suffix);
        try {
            try (FileOutputStream fos = new FileOutputStream(tmp)) {
                fos.write(image);
            }
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(tmp.getAbsolutePath(), bounds);
            int w = bounds.outWidth;
            int h = bounds.outHeight;
            if (w <= 0 || h <= 0) {
                throw new IOException("无法解码图片");
            }
            int sample = 1;
            int maxSide = Math.max(w, h);
            while (maxSide / sample > 2400) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
            Bitmap bmp = BitmapFactory.decodeFile(tmp.getAbsolutePath(), opts);
            if (bmp == null) {
                throw new IOException("无法解码图片");
            }
            int degrees = 0;
            try {
                ExifInterface exif = new ExifInterface(tmp.getAbsolutePath());
                int orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL);
                if (orientation == ExifInterface.ORIENTATION_ROTATE_90) {
                    degrees = 90;
                } else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) {
                    degrees = 180;
                } else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) {
                    degrees = 270;
                }
            } catch (Throwable ignored) {
            }
            if (degrees != 0) {
                Matrix m = new Matrix();
                m.postRotate(degrees);
                Bitmap rotated = Bitmap.createBitmap(bmp, 0, 0,
                        bmp.getWidth(), bmp.getHeight(), m, true);
                if (rotated != bmp) {
                    bmp.recycle();
                    bmp = rotated;
                }
            }
            return bmp;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private static List<String> collectOcrSegments(Text text) {
        List<String> raw = new ArrayList<>();
        if (text == null) {
            return raw;
        }
        for (Text.TextBlock block : text.getTextBlocks()) {
            if (block == null) {
                continue;
            }
            if (block.getText() != null) {
                raw.add(block.getText());
            }
            for (Text.Line line : block.getLines()) {
                if (line != null && line.getText() != null) {
                    raw.add(line.getText());
                }
            }
        }
        List<String> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String s : raw) {
            String n = normalize(s);
            if (n.length() >= 2 && seen.add(n)) {
                out.add(n);
            }
        }
        return out;
    }

    private static List<Song> matchSongs(Library lib, List<String> segments) {
        List<Song> out = new ArrayList<>();
        if (lib == null || segments.isEmpty()) {
            return out;
        }
        Set<Integer> idHints = new HashSet<>();
        Pattern idPattern = Pattern.compile("id[^0-9]{0,2}(\\d{3,5})");
        for (String seg : segments) {
            Matcher m = idPattern.matcher(seg);
            while (m.find()) {
                try {
                    idHints.add(Integer.parseInt(m.group(1)));
                } catch (Throwable ignored) {
                }
            }
        }
        Map<Song, Double> scored = new LinkedHashMap<>();
        for (Song song : lib.songs) {
            if (song == null) {
                continue;
            }
            double best = 0;
            List<String> terms = new ArrayList<>();
            String t = normalize(song.title);
            if (t.length() >= 2) {
                terms.add(t);
            }
            for (String alias : song.aliases) {
                String a = normalize(alias);
                if (a.length() >= 2 && !terms.contains(a)) {
                    terms.add(a);
                }
            }
            for (String term : terms) {
                for (String seg : segments) {
                    double sc = similarity(term, seg);
                    if (sc > best) {
                        best = sc;
                        if (best >= 1.0) {
                            break;
                        }
                    }
                }
                if (best >= 1.0) {
                    break;
                }
            }
            if (idHints.contains(song.id)) {
                best = Math.max(best, 0.95);
            }
            String artist = normalize(song.artist);
            if (best > 0 && artist.length() >= 3) {
                for (String seg : segments) {
                    if (seg.contains(artist)) {
                        best = Math.min(1.0, best + 0.04);
                        break;
                    }
                }
            }
            if (best >= MATCH_THRESHOLD) {
                scored.put(song, best);
            }
        }
        List<Map.Entry<Song, Double>> list = new ArrayList<>(scored.entrySet());
        Collections.sort(list, (a, b) -> Double.compare(b.getValue(), a.getValue()));
        int limit = Math.min(8, list.size());
        for (int i = 0; i < limit; i++) {
            out.add(list.get(i).getKey());
        }
        return out;
    }

    private static double similarity(String term, String seg) {
        if (term.isEmpty() || seg.isEmpty()) {
            return 0;
        }
        if (term.equals(seg)) {
            return 1.0;
        }
        if (seg.contains(term)) {
            double ratio = (double) term.length() / (double) seg.length();
            return 0.70 + 0.25 * ratio;
        }
        if (term.contains(seg)) {
            double ratio = (double) seg.length() / (double) term.length();
            return 0.66 + 0.22 * ratio;
        }
        int a = term.length();
        int b = seg.length();
        if (a < 2 || b < 2) {
            return 0;
        }
        if (a > b * 2 + 2 || b > a * 2 + 2) {
            return 0;
        }
        double dice = diceCoefficient(term, seg);
        double lev = 0;
        if (Math.abs(a - b) <= 2 && Math.max(a, b) <= 48) {
            lev = 0.95 * (1.0 - (double) editDistance(term, seg) / (double) Math.max(a, b));
        }
        return Math.max(dice, lev);
    }

    private static double diceCoefficient(String a, String b) {
        if (a.length() < 2 || b.length() < 2) {
            return 0;
        }
        Map<Integer, Integer> counts = new HashMap<>();
        for (int i = 0; i + 1 < a.length(); i++) {
            int key = (a.charAt(i) << 16) | a.charAt(i + 1);
            Integer c = counts.get(key);
            counts.put(key, c == null ? 1 : c + 1);
        }
        int common = 0;
        for (int i = 0; i + 1 < b.length(); i++) {
            int key = (b.charAt(i) << 16) | b.charAt(i + 1);
            Integer c = counts.get(key);
            if (c != null && c > 0) {
                counts.put(key, c - 1);
                common++;
            }
        }
        return 2.0 * common / (double) ((a.length() - 1) + (b.length() - 1));
    }

    private static int editDistance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= b.length(); j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                int v = Math.min(prev[j] + 1, cur[j - 1] + 1);
                cur[j] = Math.min(v, prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = cur;
            cur = tmp;
        }
        return prev[b.length()];
    }

    /**
     * 旧版接口用长度 5 的数组表示谱面物量：tap, hold, slide, touch, break。
     */
    private static void applyNoteArray(Chart c, JSONArray na) {
        int[] v = new int[5];
        for (int j = 0; j < 5 && j < na.length(); j++) {
            v[j] = na.optInt(j, 0);
        }
        c.tap = v[0];
        c.hold = v[1];
        c.slide = v[2];
        c.touch = v[3];
        c.breakCount = v[4];
        c.noteCount = v[0] + v[1] + v[2] + v[3] + v[4];
    }

    /** 首选曲绘地址；完整候选列表见 {@link #coverUrls(Song)}。 */
    static String coverUrl(Song s) {
        List<String> urls = coverUrls(s);
        return urls.isEmpty() ? "" : urls.get(0);
    }

    /**
     * 依次尝试的曲绘地址。常规曲目走 LXNS 资源站（新曲也能取到），
     * 宴会場曲目走 Diving-Fish（LXNS 资源站没有宴会場曲绘），两者互为兜底。
     */
    static List<String> coverUrls(Song s) {
        List<String> urls = new ArrayList<>();
        if (s == null) {
            return urls;
        }
        if (s.cover != null && !s.cover.isEmpty()) {
            urls.add(s.cover);
        }
        if (s.id > 0) {
            String lxns = "https://assets2.lxns.net/maimai/jacket/" + s.id + ".png";
            String df = String.format(Locale.ROOT, "https://www.diving-fish.com/covers/%05d.png", s.id);
            boolean utage = s.genre != null && s.genre.contains("宴");
            if (utage) {
                if (!urls.contains(df)) {
                    urls.add(df);
                }
                if (!urls.contains(lxns)) {
                    urls.add(lxns);
                }
            } else {
                if (!urls.contains(lxns)) {
                    urls.add(lxns);
                }
                if (!urls.contains(df)) {
                    urls.add(df);
                }
            }
        }
        return urls;
    }

    /** 本地磁盘缓存文件（小尺寸 JPEG），与内存缓存互补。 */
    static File coverCacheFile(Context ctx, Song s) {
        if (ctx == null || s == null || s.id <= 0) {
            return null;
        }
        File dir = new File(ctx.getCacheDir(), "cover-cache");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            return null;
        }
        return new File(dir, s.id + ".jpg");
    }

    /**
     * 读取曲绘：优先本地磁盘缓存，其次按候选地址依次下载；
     * 下载成功后压成小尺寸 JPEG 落盘，后续同一首歌无需再联网。
     */
    static Bitmap loadCoverBitmap(Context ctx, Song s) {
        File file = coverCacheFile(ctx, s);
        if (file != null && file.isFile() && file.length() > 0) {
            byte[] cached = readBytesOrNull(file);
            Bitmap bmp = cached == null ? null : decodeCover(cached);
            if (bmp != null) {
                return bmp;
            }
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
        for (String url : coverUrls(s)) {
            try {
                byte[] data = httpGetBytes(url);
                if (data == null || data.length == 0) {
                    continue;
                }
                Bitmap bmp = decodeCover(data);
                if (bmp == null) {
                    continue;
                }
                if (file != null) {
                    saveCover(file, bmp);
                }
                return bmp;
            } catch (Throwable ignored) {
                // 换下一个候选地址
            }
        }
        return null;
    }

    private static Bitmap decodeCover(byte[] data) {
        if (data == null || data.length == 0) {
            return null;
        }
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(data, 0, data.length, bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        int sample = 1;
        int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
        while (maxSide / sample > 360) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        return BitmapFactory.decodeByteArray(data, 0, data.length, opts);
    }

    private static void saveCover(File file, Bitmap bmp) {
        File tmp = new File(file.getParentFile(), file.getName() + ".tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            if (!bmp.compress(Bitmap.CompressFormat.JPEG, 88, out)) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                return;
            }
            out.flush();
        } catch (Throwable ignored) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (tmp.length() <= 0) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return;
        }
        if (!tmp.renameTo(file)) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
        }
    }

    private static byte[] readBytesOrNull(File f) {
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------ 工具

    private static String httpGet(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("User-Agent", "MaimaiHelper");
        int code = conn.getResponseCode();
        InputStream is = code >= 200 && code < 300
                ? conn.getInputStream() : conn.getErrorStream();
        String body = readAll(is);
        conn.disconnect();
        if (code < 200 || code >= 300) {
            throw new IOException("HTTP " + code);
        }
        return body;
    }

    static byte[] httpGetBytes(String url) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        conn.setInstanceFollowRedirects(true);
        conn.setRequestProperty("Accept", "image/*,*/*;q=0.8");
        conn.setRequestProperty("User-Agent", "MaimaiHelper");
        conn.setRequestProperty("Connection", "keep-alive");
        boolean ok = false;
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IOException("HTTP " + code);
            }
            try (InputStream is = conn.getInputStream();
                 ByteArrayOutputStream bos = new ByteArrayOutputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = is.read(buf)) != -1) {
                    bos.write(buf, 0, n);
                }
                ok = true;
                return bos.toByteArray();
            }
        } finally {
            if (!ok) {
                conn.disconnect();
            }
        }
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) {
            return "";
        }
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) != -1) {
                bos.write(buf, 0, n);
            }
            return new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            try {
                is.close();
            } catch (IOException ignored) {
            }
        }
    }

    private static String readFile(File f) throws IOException {
        try (FileInputStream in = new FileInputStream(f);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static void writeFile(File f, String text) throws IOException {
        try (FileOutputStream out = new FileOutputStream(f)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static String firstNonEmpty(String... values) {
        for (String v : values) {
            if (v != null && !v.isEmpty()) {
                return v;
            }
        }
        return "";
    }

    private static String strOf(JSONObject o, String key) {
        if (o == null || !o.has(key) || o.isNull(key)) {
            return "";
        }
        Object v = o.opt(key);
        if (v == null) {
            return "";
        }
        String s = String.valueOf(v).trim();
        return "null".equals(s) ? "" : s;
    }

    private static int optIntAny(JSONObject o, String key, int def) {
        if (o == null || !o.has(key) || o.isNull(key)) {
            return def;
        }
        Object v = o.opt(key);
        if (v instanceof Number) {
            return ((Number) v).intValue();
        }
        if (v != null) {
            try {
                return (int) Math.round(Double.parseDouble(String.valueOf(v).trim()));
            } catch (Throwable ignored) {
            }
        }
        return def;
    }

    private static int optIntFrom(JSONObject primary, JSONObject fallback, String key) {
        int v = optIntAny(primary, key, Integer.MIN_VALUE);
        if (v != Integer.MIN_VALUE) {
            return v;
        }
        v = optIntAny(fallback, key, Integer.MIN_VALUE);
        return v == Integer.MIN_VALUE ? 0 : v;
    }
}
