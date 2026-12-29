package local.tv.nmremote;

import org.json.JSONArray;
import org.json.JSONObject;
import java.net.URI;
import java.util.*;
import java.util.regex.*;

final class Catalog {
    static final String[] CODES = {"nf", "pv", "hs", "lg", "hianime"};
    static final String[] NAMES = {"Netflix", "Prime Video", "Disney+", "Lionsgate Play", "HiAnime"};
    static final String[] SHORT_NAMES = {"Netflix", "Prime", "Disney+", "Lionsgate", "HiAnime"};
    static final int[] BRAND_COLORS = {0xFFE50914, 0xFF00A8E1, 0xFF1F6FEB, 0xFFD97706, 0xFFF43F5E};
    static final String[] PAGES = {"all", "movie", "show"};
    static final int MAX_EPISODES = 500;
    private static final Pattern HTML_NUM_ENTITY = Pattern.compile("&#(x?[0-9a-fA-F]+);");
    private static final Pattern EP_PREFIX = Pattern.compile("^\\s*(?:Episode|Ep\\.?)\\s*\\d+\\s*[:\\-–—.]?\\s*", Pattern.CASE_INSENSITIVE);

    record Item(int provider, String id, String title, String art, String meta, String summary) {}
    record Row(String title, List<Item> items) {}
    record Page(List<Item> featured, List<Row> shelves) {}
    record EpisodePage(List<Item> episodes, boolean hasMore, int nextPage, String nextSeasonId) {
        static final EpisodePage EMPTY = new EpisodePage(Collections.emptyList(), false, 0, "");
    }
    record Detail(Item item, List<Item> seasons, int selected, List<Item> episodes,
                  EpisodePage episodePage, String epPoster, List<String> languages,
                  String rating, String genres, String cast, String director,
                  String maturity, List<Item> suggestions) {
        Detail(Item item, List<Item> seasons, int selected, List<Item> episodes) {
            this(item, seasons, selected, episodes, EpisodePage.EMPTY, "",
                Collections.emptyList(), "", "", "", "", "", Collections.emptyList());
        }
    }
    record Video(String url, String referrer, String name) {}

    static String decodeHtml(String raw) {
        if (raw == null || raw.indexOf('&') < 0) return raw == null ? "" : raw;
        String s = raw
            .replace("&amp;", "&")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&nbsp;", " ")
            .replace("&#39;", "'")
            .replace("&#x27;", "'");
        if (s.indexOf("&#") < 0) return s;
        Matcher m = HTML_NUM_ENTITY.matcher(s);
        StringBuffer sb = new StringBuffer(s.length());
        while (m.find()) {
            String token = m.group(1);
            try {
                int cp = token.startsWith("x") || token.startsWith("X")
                    ? Integer.parseInt(token.substring(1), 16)
                    : Integer.parseInt(token);
                if (cp > 0 && cp <= 0x10FFFF) {
                    m.appendReplacement(sb, Matcher.quoteReplacement(new String(Character.toChars(cp))));
                    continue;
                }
            } catch (IllegalArgumentException ignored) {}
            m.appendReplacement(sb, Matcher.quoteReplacement(m.group(0)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    static String field(JSONObject obj, String... keys) {
        if (obj != null) for (String key : keys) {
            Object v = obj.opt(key);
            if (v instanceof String || v instanceof Number) {
                String text = decodeHtml(v.toString()).trim();
                if (!text.isEmpty() && !"null".equalsIgnoreCase(text)) return text;
            }
        }
        return "";
    }

    static String id(Object v) {
        if (v instanceof JSONObject obj) v = obj.opt("id");
        if (v instanceof Number num) {
            long n = num.longValue();
            if (n <= 0 || n >= 10000000000000000L || n != num.doubleValue()) return "";
            return Long.toString(n);
        }
        return v instanceof String s && s.trim().matches("[A-Za-z0-9_-]{1,47}") ? s.trim() : "";
    }

    static boolean secure(String url) {
        if (url == null || url.length() >= 4096 || !url.startsWith("https://")) return false;
        try {
            URI uri = URI.create(url);
            return uri.getHost() != null && uri.getUserInfo() == null && uri.getFragment() == null;
        } catch (IllegalArgumentException e) { return false; }
    }

    static boolean isVerticalArt(String url) {
        if (url == null || url.isEmpty()) return false;
        return url.contains("/v/") || url.contains("/poster/v/");
    }

    static String image(String pattern, String id) {
        if (id(id).isEmpty() || pattern.isEmpty()) return "";
        String u = pattern.replace("------------------", id);
        if (!secure(u)) return "";
        URI uri = URI.create(u);
        String host = uri.getHost();
        if (uri.getPort() != -1) return "";
        return host.equals("imgcdn.kim") ||
            (host.endsWith(".nflxso.net") && uri.normalize().getPath().startsWith("/dnm/api/")) ? u : "";
    }

    static String cleanEpisodeTitle(String raw, String epNum) {
        String text = decodeHtml(raw).trim();
        if (text.isEmpty()) return "";
        String stripped = EP_PREFIX.matcher(text).replaceFirst("").trim();
        if (!stripped.isEmpty() && !stripped.equals(epNum)) return stripped;
        return text;
    }

    static String episodeMeta(JSONObject obj) {
        if (obj == null) return "";
        List<String> parts = new ArrayList<>();
        String epNum = field(obj, "ep");
        JSONArray info = obj.optJSONArray("info");
        if (info != null) {
            String date = "", rating = "", runtime = "";
            for (int i = 0; i < info.length(); i++) {
                String v = decodeHtml(info.optString(i, "")).trim();
                if (v.isEmpty()) continue;
                if (v.matches(".*\\d+\\s*[hm].*") && v.length() <= 12) runtime = v;
                else if (v.startsWith("U/A") || v.startsWith("TV-") || v.equals("A") || v.equals("PG") || v.equals("R")) rating = v;
                else if (date.isEmpty()) date = v;
            }
            if (!runtime.isEmpty()) parts.add(runtime);
            if (!date.isEmpty()) parts.add(date);
            if (!rating.isEmpty()) parts.add(rating);
        }
        if (parts.isEmpty()) {
            String time = field(obj, "time", "runtime", "duration");
            if (!time.isEmpty()) parts.add(time);
            String year = field(obj, "year");
            if (!year.isEmpty()) parts.add(year);
        }
        if (parts.isEmpty() && !epNum.isEmpty()) return "EP " + epNum;
        return String.join("  ·  ", parts);
    }

    static Item info(JSONObject obj, int provider, String id, String art) {
        List<String> parts = new ArrayList<>();
        for (String key : new String[]{"year", "runtime", "ua", "hdsd"}) {
            String s = field(obj, key);
            if (!s.isEmpty()) parts.add(s);
        }
        return new Item(provider, id, field(obj, "title", "name", "t", "ep", "s"), art,
            String.join("  ·  ", parts), field(obj, "description", "desc", "ep_desc"));
    }

    static Item episodeInfo(JSONObject obj, int provider, String id, String art) {
        if (obj == null) return new Item(provider, id, "", art, "", "");
        String epNum = field(obj, "ep");
        String rawTitle = field(obj, "t", "title", "name");
        String title = rawTitle.isEmpty()
            ? (epNum.isEmpty() ? "" : (epNum.matches("\\d+") ? "Episode " + epNum : epNum))
            : cleanEpisodeTitle(rawTitle, epNum);
        String meta = episodeMeta(obj);
        if (!epNum.isEmpty() && !meta.startsWith("EP ")) {
            meta = meta.isEmpty() ? "EP " + epNum : "EP " + epNum + "  ·  " + meta;
        }
        String desc = field(obj, "ep_desc", "desc", "description");
        return new Item(provider, id, title, art, meta, desc);
    }

    static List<Item> items(Object data, int provider, String pattern) {
        return items(data, provider, pattern, 80, false);
    }

    static List<Item> items(Object data, int provider, String pattern, int limit, boolean episodes) {
        List<Item> result = new ArrayList<>();
        if (data instanceof String csv) data = new JSONArray(Arrays.asList(csv.split(",", limit + 1)));
        if (data instanceof JSONArray array) {
            for (int i = 0; i < array.length() && result.size() < limit; i++) {
                Object value = array.opt(i);
                String key = id(value);
                if (key.isEmpty()) continue;
                JSONObject obj = array.optJSONObject(i);
                String art = image(pattern, key);
                result.add(episodes ? episodeInfo(obj, provider, key, art) : info(obj, provider, key, art));
            }
        }
        return result;
    }

    static Page page(JSONObject json) { return page(json, 0); }

    static Page page(JSONObject json, int provider) {
        List<Item> features = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        String wide = field(json, "detailsimgcdn", "imgcdn_h", "imgcdn");
        String cardPattern = field(json, "imgcdn_h", "imgcdn");
        if (provider == 2 && !field(json, "imgcdn_h").isEmpty()) {
            cardPattern = field(json, "imgcdn_h");
        }
        JSONArray slider = json.optJSONArray("slider");
        for (int i = 0; slider != null && i < slider.length() && features.size() < 12; i++) {
            JSONObject obj = slider.optJSONObject(i);
            String key = id(obj);
            if (key.isEmpty()) continue;
            String art = image(field(obj, "img"), key);
            features.add(info(obj, provider, key, art.isEmpty() ? image(wide, key) : art));
        }
        JSONArray posts = json.optJSONArray("post");
        for (int i = 0; posts != null && i < posts.length() && rows.size() < 64; i++) {
            JSONObject row = posts.optJSONObject(i);
            if (row == null) continue;
            List<Item> cards = items(row.opt("ids"), provider, cardPattern, 80, false);
            if (!cards.isEmpty()) rows.add(new Row(field(row, "cate"), cards));
        }
        if (features.isEmpty() && !rows.isEmpty()) {
            Item first = rows.get(0).items().get(0);
            String art = image(wide, first.id());
            features.add(new Item(provider, first.id(), first.title(),
                art.isEmpty() ? first.art() : art, first.meta(), first.summary()));
        }
        return new Page(features, rows);
    }

    static EpisodePage episodePage(JSONObject json, int provider, String epPosterPattern, String fallbackSeasonId) {
        List<Item> eps = items(json.opt("episodes"), provider, epPosterPattern, MAX_EPISODES, true);
        boolean more = "1".equals(field(json, "nextPageShow"));
        int next = 0;
        String nextRaw = field(json, "nextPage");
        if (!nextRaw.isEmpty()) {
            try { next = Integer.parseInt(nextRaw); } catch (NumberFormatException ignored) {}
        }
        String nextSeason = id(json.opt("nextPageSeason"));
        if (nextSeason.isEmpty()) nextSeason = fallbackSeasonId;
        if (next <= 0) more = false;
        return new EpisodePage(eps, more, next, nextSeason);
    }

    static Detail detail(JSONObject json, Item original) {
        String art = image(field(json, "main_poster"), original.id());
        String epPoster = field(json, "ep_poster");
        String morePoster = field(json, "morelike_poster");
        if (morePoster.isEmpty()) morePoster = epPoster;
        Item item = info(json, original.provider(), original.id(), art.isEmpty() ? original.art() : art);
        JSONArray a = json.optJSONArray("season");
        List<Item> seasons = items(a, original.provider(), "", 80, false);
        int selected = 0;
        for (int i = 0; a != null && i < a.length(); i++) {
            JSONObject obj = a.optJSONObject(i);
            if (obj == null || !obj.optBoolean("selected")) continue;
            for (int j = 0; j < seasons.size(); j++) {
                if (seasons.get(j).id().equals(id(obj))) selected = j;
            }
        }
        String selectedSeasonId = seasons.isEmpty() ? original.id() : seasons.get(selected).id();
        EpisodePage epPage = episodePage(json, original.provider(), epPoster, selectedSeasonId);
        List<String> langs = new ArrayList<>();
        JSONArray langArr = json.optJSONArray("lang");
        for (int i = 0; langArr != null && i < langArr.length(); i++) {
            JSONObject lo = langArr.optJSONObject(i);
            String name = field(lo, "l", "name", "label");
            String code = field(lo, "s");
            if (!name.isEmpty() && !"unknown".equalsIgnoreCase(name) && !"und".equalsIgnoreCase(code) && !langs.contains(name)) {
                langs.add(name);
            }
        }
        String rating = "", genres = "", cast = "", director = "", maturity = "";
        JSONArray details = json.optJSONArray("moredetails");
        for (int i = 0; details != null && i < details.length(); i++) {
            JSONObject row = details.optJSONObject(i);
            String k = field(row, "k").toLowerCase(Locale.ROOT);
            String v = field(row, "v");
            if (v.isEmpty()) continue;
            if (k.contains("rating")) rating = v;
            else if (k.contains("genre")) genres = v;
            else if (k.contains("cast")) cast = v;
            else if (k.contains("director")) director = v;
            else if (k.contains("maturity desc")) maturity = v;
        }
        List<Item> suggestions = items(json.opt("suggest"), original.provider(), morePoster, 24, false);
        return new Detail(item, seasons, selected, epPage.episodes(), epPage, epPoster,
            langs, rating, genres, cast, director, maturity, suggestions);
    }

    static List<Item> search(JSONObject json, int provider) {
        String source = field(json, "ott");
        if (!source.isEmpty() && !CODES[provider].equals(source)) throw new IllegalArgumentException();
        List<Item> list = items(json.opt("searchResult"), provider, field(json, "imgcdn", "imgcdn_h"));
        return list.isEmpty() ? items(json.opt("results"), provider, field(json, "imgcdn", "imgcdn_h")) : list;
    }

    static List<Item> merge(List<List<Item>> feeds, int provider, String query) {
        List<Item> result = new ArrayList<>();
        for (int pass = 0; pass < 2; pass++) for (int i = 0; i < 80; i++) {
            for (List<Item> feed : feeds) {
                if (i >= feed.size()) continue;
                Item card = feed.get(i);
                if ((provider < 0 || card.provider() == provider) &&
                    card.title().equalsIgnoreCase(query) == (pass == 0)) result.add(card);
            }
        }
        return result;
    }

    static Video video(JSONObject json, Item item) {
        String url = field(json, "video_link"), ref = field(json, "referer"), title = field(json, "title");
        if (!secure(url)) throw new IllegalArgumentException();
        return new Video(url, secure(ref) ? ref : "", title.isEmpty() ? item.title() : title);
    }
}
