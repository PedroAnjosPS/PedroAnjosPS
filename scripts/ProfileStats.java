import java.net.URI;
import java.net.HttpURLConnection;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.ZoneOffset;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Gera os cards SVG do perfil (tema retrô / RPG) a partir da API REST do GitHub.
 *
 * Uso:  java scripts/ProfileStats.java
 * Variáveis de ambiente:
 *   GH_USER       usuário do GitHub (padrão: PedroAnjosPS)
 *   GITHUB_TOKEN  token opcional (aumenta o limite de requisições de 60 para 5000/h)
 *   STATS_CACHE   pasta opcional para cachear respostas (útil ao rodar localmente sem token)
 *   OUT_DIR       pasta de saída dos SVGs (padrão: assets)
 *
 * Sem dependências externas: apenas Java 21.
 */
public class ProfileStats {

    static final String USER = env("GH_USER", "PedroAnjosPS");
    static final String TOKEN = System.getenv("GITHUB_TOKEN");
    static final Path CACHE = System.getenv("STATS_CACHE") == null ? null : Path.of(System.getenv("STATS_CACHE"));
    static final Path OUT = Path.of(env("OUT_DIR", "assets"));

    // ---------- Paleta (noite em um reino de fantasia + toque de PS1) ----------
    static final String BG = "#0b1410";
    static final String PANEL = "#10201a";
    static final String GOLD = "#d4af37";
    static final String GOLD_DARK = "#6b5414";
    static final String TEXT = "#f3e9c6";
    static final String MUTED = "#9fb39a";
    static final String GREEN = "#5fbf6b";
    static final String HEART = "#e0453a";
    static final String EMPTY = "#26362d";
    static final String FONT = "'Press Start 2P','Courier New',Courier,monospace";

    static final Map<String, String> LANG_COLORS = Map.ofEntries(
            Map.entry("Java", "#b07219"), Map.entry("C#", "#178600"), Map.entry("PHP", "#4F5D95"),
            Map.entry("JavaScript", "#f1e05a"), Map.entry("TypeScript", "#3178c6"), Map.entry("HTML", "#e34c26"),
            Map.entry("CSS", "#663399"), Map.entry("SCSS", "#c6538c"), Map.entry("Game Maker Language", "#71b417"),
            Map.entry("TSQL", "#e38c00"), Map.entry("Python", "#3572A5"), Map.entry("Hack", "#878787"),
            Map.entry("Dockerfile", "#384d54"), Map.entry("Shell", "#89e051"), Map.entry("Batchfile", "#C1F12E"));

    record Repo(String name, String description, int stars, int forks, boolean fork,
                Map<String, Long> languages, int myCommits, int totalCommits, int collaborators) {}

    public static void main(String[] args) throws Exception {
        Map<String, Object> user = obj(getJson("https://api.github.com/users/" + USER));
        List<Object> rawRepos = getAll("https://api.github.com/users/" + USER + "/repos?per_page=100&type=owner");

        List<Repo> own = new ArrayList<>();
        int forksMade = 0;
        for (Object o : rawRepos) {
            Map<String, Object> r = obj(o);
            String name = str(r.get("name"));
            if (bool(r.get("fork"))) { forksMade++; continue; }
            if (name.equalsIgnoreCase(USER)) continue; // repositório do próprio perfil

            Map<String, Long> langs = new HashMap<>();
            int mine = 0, total = 0, people = 0;
            try {
                Object l = getJson("https://api.github.com/repos/" + USER + "/" + name + "/languages");
                if (l instanceof Map<?, ?> m) m.forEach((k, v) -> langs.put((String) k, ((Number) v).longValue()));

                for (Object c : getAll("https://api.github.com/repos/" + USER + "/" + name + "/contributors?per_page=100")) {
                    Map<String, Object> cm = obj(c);
                    int n = num(cm.get("contributions"));
                    total += n;
                    if (USER.equalsIgnoreCase(str(cm.get("login")))) mine += n;
                    if ("User".equals(str(cm.get("type")))) people++;
                }
            } catch (IllegalStateException e) {
                if (System.getenv("ALLOW_PARTIAL") == null) throw e;
                System.err.println("aviso: dados parciais para " + name + " -> " + e.getMessage().lines().findFirst().orElse(""));
            }
            own.add(new Repo(name, str(r.get("description")), num(r.get("stargazers_count")),
                    num(r.get("forks_count")), false, langs, mine, total, people));
        }

        Files.createDirectories(OUT);
        write("stats.svg", statsCard(user, own, forksMade));
        write("languages.svg", languagesCard(own));
        write("top-commits.svg", topCommitsCard(own));
        write("top-party.svg", partyCard(own));
        System.out.printf("OK: %d repositórios autorais, %d forks feitos, %d commits.%n",
                own.size(), forksMade, own.stream().mapToInt(Repo::myCommits).sum());
    }

    // =====================================================================
    //  CARDS
    // =====================================================================

    static final int W = 420, H = 250;

    static String statsCard(Map<String, Object> user, List<Repo> repos, int forksMade) {
        int commits = repos.stream().mapToInt(Repo::myCommits).sum();
        int stars = repos.stream().mapToInt(Repo::stars).sum();
        int forksRecv = repos.stream().mapToInt(Repo::forks).sum();
        long collabs = repos.stream().filter(r -> r.collaborators() > 1).count();
        int followers = num(user.get("followers"));

        LocalDate since = OffsetDateTime.parse(str(user.get("created_at"))).toLocalDate();
        Period p = Period.between(since, LocalDate.now(ZoneOffset.UTC));
        String playtime = p.getYears() + "a " + p.getMonths() + "m";

        // Nível gamificado: a cada 50 commits sobe um nível
        int level = commits / 50 + 1;
        int xp = commits % 50;

        StringBuilder s = frame("STATUS DO JOGADOR", "△"); // △
        // Nível + corações + barra de XP
        s.append(text(24, 70, "LV " + level, GOLD, 15, "bold"));
        int hearts = Math.min(10, Math.max(3, (int) Math.round(repos.size() / 3.0)));
        for (int i = 0; i < hearts; i++) s.append(heart(110 + i * 22, 57, 2, HEART));
        s.append(text(24, 92, "XP", MUTED, 10, "normal"));
        s.append(segBar(52, 84, 16, xp / 50.0, GREEN, 15, 9));
        s.append(text(W - 24, 92, xp + "/50", MUTED, 10, "normal", "end"));

        String[][] rows = {
                {"Projetos autorais", String.valueOf(repos.size())},
                {"Commits", String.valueOf(commits)},
                {"Estrelas recebidas", String.valueOf(stars)},
                {"Forks recebidos", String.valueOf(forksRecv)},
                {"Forks realizados", String.valueOf(forksMade)},
                {"Projetos em equipe", String.valueOf(collabs)},
                {"Seguidores", String.valueOf(followers)},
                {"Tempo de jogo", playtime},
        };
        int y = 122;
        for (int i = 0; i < rows.length; i++) {
            int col = i % 2, x = col == 0 ? 24 : 212;
            if (i > 0 && col == 0) y += 30;
            s.append(gem(x, y - 9, col == 0 ? GREEN : GOLD));
            s.append(text(x + 14, y, rows[i][0], MUTED, 10, "normal"));
            s.append(text(col == 0 ? x + 170 : W - 24, y, rows[i][1], TEXT, 12, "bold", "end"));
        }
        return close(s);
    }

    static String languagesCard(List<Repo> repos) {
        Map<String, Long> total = new HashMap<>();
        repos.forEach(r -> r.languages().forEach((k, v) -> total.merge(k, v, Long::sum)));
        long sum = total.values().stream().mapToLong(Long::longValue).sum();
        List<Map.Entry<String, Long>> sorted = new ArrayList<>(total.entrySet());
        sorted.sort(Map.Entry.<String, Long>comparingByValue().reversed());

        StringBuilder s = frame("INVENTÁRIO · LINGUAGENS", "○"); // ○
        int y = 72;
        long others = 0;
        for (int i = 0; i < sorted.size(); i++) {
            if (i >= 6) { others += sorted.get(i).getValue(); continue; }
            y = langRow(s, y, sorted.get(i).getKey(), sorted.get(i).getValue() / (double) sum);
        }
        if (others > 0) langRow(s, y, "Outras", others / (double) sum);
        return close(s);
    }

    static int langRow(StringBuilder s, int y, String lang, double pct) {
        String color = LANG_COLORS.getOrDefault(lang, "#8a8a8a");
        String label = lang.equals("Game Maker Language") ? "GameMaker" : lang;
        s.append(rect(24, y - 10, 10, 10, color));
        s.append(text(42, y, label, TEXT, 11, "normal"));
        s.append(segBar(150, y - 10, 16, pct, color, 9, 10));
        s.append(text(W - 24, y, String.format(Locale.ROOT, "%.1f%%", pct * 100), MUTED, 10, "normal", "end"));
        return y + 25;
    }

    static String topCommitsCard(List<Repo> repos) {
        List<Repo> top = repos.stream().filter(r -> r.myCommits() > 0)
                .sorted(Comparator.comparingInt(Repo::myCommits).reversed()).limit(6).toList();
        int max = top.isEmpty() ? 1 : top.get(0).myCommits();
        StringBuilder s = frame("QUEST LOG · MAIS COMMITS", "✕"); // ✕
        int y = 74;
        for (int i = 0; i < top.size(); i++) {
            Repo r = top.get(i);
            s.append(text(24, y, i == 0 ? "▶" : String.valueOf(i + 1), i == 0 ? GOLD : MUTED, 10, "bold"));
            s.append(text(42, y, trunc(r.name(), 26), TEXT, 11, "normal"));
            s.append(segBar(258, y - 10, 10, r.myCommits() / (double) max, GREEN, 8, 10));
            s.append(text(W - 24, y, String.valueOf(r.myCommits()), GOLD, 11, "bold", "end"));
            y += 28;
        }
        return close(s);
    }

    static String partyCard(List<Repo> repos) {
        List<Repo> top = repos.stream()
                .sorted(Comparator.comparingInt(Repo::collaborators).reversed()
                        .thenComparing(Comparator.comparingInt((Repo r) -> r.forks() + r.stars()).reversed())
                        .thenComparing(Comparator.comparingInt(Repo::totalCommits).reversed()))
                .limit(6).toList();
        StringBuilder s = frame("PARTY · COLABORAÇÃO", "□"); // □
        s.append(text(W - 24, H - 20, "☺ devs  ★ estrelas  ⑂ forks", MUTED, 9, "normal", "end"));
        int y = 74;
        for (Repo r : top) {
            s.append(gem(24, y - 9, r.collaborators() > 1 ? GOLD : GREEN));
            s.append(text(40, y, trunc(r.name(), 28), TEXT, 11, "normal"));
            s.append(text(W - 120, y, "☺" + r.collaborators(), r.collaborators() > 1 ? GOLD : MUTED, 11, "bold", "end"));
            s.append(text(W - 72, y, "★" + r.stars(), r.stars() > 0 ? GOLD : MUTED, 11, "bold", "end"));
            s.append(text(W - 24, y, "⑂" + r.forks(), r.forks() > 0 ? GOLD : MUTED, 11, "bold", "end"));
            y += 28;
        }
        return close(s);
    }

    // =====================================================================
    //  PRIMITIVAS SVG
    // =====================================================================

    /** Moldura estilo caixa de diálogo de RPG, com scanlines de CRT. */
    static StringBuilder frame(String title, String symbol) {
        StringBuilder s = new StringBuilder();
        s.append("<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"").append(W).append("\" height=\"").append(H)
         .append("\" viewBox=\"0 0 ").append(W).append(' ').append(H).append("\" role=\"img\" aria-label=\"")
         .append(esc(title)).append("\" shape-rendering=\"crispEdges\">\n");
        s.append("<defs><pattern id=\"scan\" width=\"4\" height=\"4\" patternUnits=\"userSpaceOnUse\">")
         .append("<rect width=\"4\" height=\"1\" fill=\"#000\" opacity=\".18\"/></pattern>")
         .append("<linearGradient id=\"bg\" x1=\"0\" y1=\"0\" x2=\"0\" y2=\"1\"><stop offset=\"0\" stop-color=\"")
         .append(PANEL).append("\"/><stop offset=\"1\" stop-color=\"").append(BG).append("\"/></linearGradient></defs>\n");
        s.append("<style>.t{font-family:").append(FONT).append(";}</style>\n");
        s.append(rect(0, 0, W, H, BG));
        s.append(rect(4, 4, W - 8, H - 8, "url(#bg)"));
        s.append("<rect x=\"6\" y=\"6\" width=\"").append(W - 12).append("\" height=\"").append(H - 12)
         .append("\" fill=\"none\" stroke=\"").append(GOLD).append("\" stroke-width=\"3\"/>\n");
        s.append("<rect x=\"12\" y=\"12\" width=\"").append(W - 24).append("\" height=\"").append(H - 24)
         .append("\" fill=\"none\" stroke=\"").append(GOLD_DARK).append("\" stroke-width=\"1\"/>\n");
        for (int[] c : new int[][]{{3, 3}, {W - 11, 3}, {3, H - 11}, {W - 11, H - 11}}) s.append(rect(c[0], c[1], 8, 8, GOLD));
        s.append(text(24, 40, symbol, GOLD, 13, "bold"));
        s.append(text(44, 40, title, GOLD, 13, "bold"));
        s.append(rect(24, 48, W - 48, 2, GOLD_DARK));
        return s;
    }

    static String close(StringBuilder s) {
        s.append("<rect x=\"4\" y=\"4\" width=\"").append(W - 8).append("\" height=\"").append(H - 8)
         .append("\" fill=\"url(#scan)\" pointer-events=\"none\"/>\n</svg>\n");
        return s.toString();
    }

    /** Barra segmentada em blocos, como medidores de jogos antigos. */
    static String segBar(int x, int y, int blocks, double pct, String color, int bw, int bh) {
        StringBuilder s = new StringBuilder();
        int filled = (int) Math.round(Math.max(0, Math.min(1, pct)) * blocks);
        if (pct > 0 && filled == 0) filled = 1;
        for (int i = 0; i < blocks; i++) s.append(rect(x + i * (bw + 2), y, bw, bh, i < filled ? color : EMPTY));
        return s.toString();
    }

    static final String[] HEART_PX = {
            ".##.##.",
            "#######",
            "#######",
            ".#####.",
            "..###..",
            "...#...",
    };

    static String heart(int x, int y, int px, String color) {
        StringBuilder s = new StringBuilder("<g>");
        for (int r = 0; r < HEART_PX.length; r++)
            for (int c = 0; c < HEART_PX[r].length(); c++)
                if (HEART_PX[r].charAt(c) == '#') s.append(rect(x + c * px, y + r * px, px, px, color));
        s.append(rect(x + px, y + px, px, px, "#ff9b8f")); // brilho
        return s.append("</g>\n").toString();
    }

    /** Pequena gema em pixel art (losango). */
    static String gem(int x, int y, String color) {
        return "<path d=\"M" + (x + 4) + " " + y + "h2l4 4v2l-4 4h-2l-4-4v-2z\" fill=\"" + color + "\"/>"
                + rect(x + 4, y + 2, 2, 2, "#ffffff") + "\n";
    }

    static String rect(int x, int y, int w, int h, String fill) {
        return "<rect x=\"" + x + "\" y=\"" + y + "\" width=\"" + w + "\" height=\"" + h + "\" fill=\"" + fill + "\"/>";
    }

    static String text(int x, int y, String t, String fill, int size, String weight) {
        return text(x, y, t, fill, size, weight, "start");
    }

    static String text(int x, int y, String t, String fill, int size, String weight, String anchor) {
        return "<text class=\"t\" x=\"" + x + "\" y=\"" + y + "\" fill=\"" + fill + "\" font-size=\"" + size
                + "\" font-weight=\"" + weight + "\" text-anchor=\"" + anchor + "\">" + esc(t) + "</text>\n";
    }

    static String trunc(String s, int n) { return s.length() <= n ? s : s.substring(0, n - 1) + "…"; }

    static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    static void write(String file, String content) throws Exception {
        Files.writeString(OUT.resolve(file), content, StandardCharsets.UTF_8);
        System.out.println("gerado: " + OUT.resolve(file));
    }

    // =====================================================================
    //  HTTP + JSON (sem dependências)
    // =====================================================================

    record Page(String body, String next) {}

    static Object getJson(String url) throws Exception { return Json.parse(fetch(url).body()); }

    static List<Object> getAll(String url) throws Exception {
        List<Object> all = new ArrayList<>();
        String next = url;
        while (next != null) {
            Page p = fetch(next);
            Object parsed = Json.parse(p.body());
            if (parsed instanceof List<?> l) all.addAll(l);
            next = p.next();
        }
        return all;
    }

    static final Pattern NEXT = Pattern.compile("<([^>]+)>;\\s*rel=\"next\"");

    static Page fetch(String url) throws Exception {
        Path cacheFile = CACHE == null ? null : CACHE.resolve(Integer.toHexString(url.hashCode()) + ".cache");
        if (cacheFile != null && Files.exists(cacheFile)) {
            String[] parts = Files.readString(cacheFile, StandardCharsets.UTF_8).split("\n", 2);
            return new Page(parts[1], parts[0].isEmpty() ? null : parts[0]);
        }
        HttpURLConnection con = (HttpURLConnection) URI.create(url).toURL().openConnection();
        con.setRequestProperty("Accept", "application/vnd.github+json");
        con.setRequestProperty("User-Agent", "profile-stats-generator");
        con.setConnectTimeout(20_000);
        con.setReadTimeout(30_000);
        if (TOKEN != null && !TOKEN.isBlank()) con.setRequestProperty("Authorization", "Bearer " + TOKEN);
        int status = con.getResponseCode();
        String body;
        if (status == 204) body = "[]"; // repositório vazio
        else if (status == 200) body = new String(con.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        else {
            String err = con.getErrorStream() == null ? "" : new String(con.getErrorStream().readAllBytes(), StandardCharsets.UTF_8);
            throw new IllegalStateException("HTTP " + status + " em " + url + ": " + err);
        }

        String next = null;
        String link = con.getHeaderField("Link");
        Matcher m = NEXT.matcher(link == null ? "" : link);
        if (m.find()) next = m.group(1);
        if (cacheFile != null) {
            Files.createDirectories(CACHE);
            Files.writeString(cacheFile, (next == null ? "" : next) + "\n" + body, StandardCharsets.UTF_8);
        }
        return new Page(body, next);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> obj(Object o) { return (Map<String, Object>) o; }
    static String str(Object o) { return o == null ? "" : o.toString(); }
    static int num(Object o) { return o == null ? 0 : ((Number) o).intValue(); }
    static boolean bool(Object o) { return Boolean.TRUE.equals(o); }
    static String env(String k, String def) { String v = System.getenv(k); return v == null || v.isBlank() ? def : v; }

    /** Parser JSON mínimo (objetos, arrays, strings, números, booleanos, null). */
    static final class Json {
        private final String s;
        private int i;
        private Json(String s) { this.s = s; }

        static Object parse(String s) { Json j = new Json(s); j.ws(); Object v = j.value(); return v; }

        private Object value() {
            ws();
            char c = s.charAt(i);
            return switch (c) {
                case '{' -> object();
                case '[' -> array();
                case '"' -> string();
                case 't' -> { i += 4; yield Boolean.TRUE; }
                case 'f' -> { i += 5; yield Boolean.FALSE; }
                case 'n' -> { i += 4; yield null; }
                default -> number();
            };
        }

        private Map<String, Object> object() {
            Map<String, Object> m = new LinkedHashMap<>();
            i++; ws();
            if (s.charAt(i) == '}') { i++; return m; }
            while (true) {
                ws(); String k = string(); ws(); i++; // ':'
                m.put(k, value()); ws();
                if (s.charAt(i++) == '}') return m;
            }
        }

        private List<Object> array() {
            List<Object> l = new ArrayList<>();
            i++; ws();
            if (s.charAt(i) == ']') { i++; return l; }
            while (true) {
                l.add(value()); ws();
                if (s.charAt(i++) == ']') return l;
            }
        }

        private String string() {
            StringBuilder b = new StringBuilder();
            i++;
            while (true) {
                char c = s.charAt(i++);
                if (c == '"') return b.toString();
                if (c == '\\') {
                    char e = s.charAt(i++);
                    switch (e) {
                        case 'n' -> b.append('\n');
                        case 't' -> b.append('\t');
                        case 'r' -> b.append('\r');
                        case 'b' -> b.append('\b');
                        case 'f' -> b.append('\f');
                        case 'u' -> { b.append((char) Integer.parseInt(s.substring(i, i + 4), 16)); i += 4; }
                        default -> b.append(e);
                    }
                } else b.append(c);
            }
        }

        private Number number() {
            int st = i;
            while (i < s.length() && "+-0123456789.eE".indexOf(s.charAt(i)) >= 0) i++;
            String n = s.substring(st, i);
            if (n.contains(".") || n.contains("e") || n.contains("E")) return Double.parseDouble(n);
            return Long.parseLong(n);
        }

        private void ws() { while (i < s.length() && Character.isWhitespace(s.charAt(i))) i++; }
    }
}
