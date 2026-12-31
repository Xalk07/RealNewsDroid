package com.realnews.droid.core;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPOutputStream;

/**
 * JVM test suite for the core layer (no Android dependencies). Runs with
 * plain javac/java; see tools/run-jvm-tests.sh.
 */
public class CoreTests {

    private static int passed = 0;
    private static int failed = 0;
    private static final List<String> failures = new ArrayList<String>();

    public static void main(String[] args) throws Exception {
        testMiniJson();
        testDateParser();
        testHtmlUtil();
        testXmlSanitizer();
        testFeedParserCbrRealBytes();
        testFeedParserZoneOfGamesStyle();
        testFeedParserAtom();
        testFeedParserRdf();
        testFeedParserMalformedAmpersand();
        testFeedParserNbspEntity();
        testFeedParserTruncated();
        testFeedParserUtf16Bom();
        testFeedParserWindows1251();
        testFeedParserEnclosuresAndExtraData();
        testFeedParserHtmlPage();
        testFeedStorePersistence();
        testFeedStoreWithLocalServer();
        testHttpGzipAndRedirect();
        testFeedDiscovery();
        testReadability();
        testFeedStoreReordering();

        System.out.println();
        System.out.println("PASSED: " + passed + "  FAILED: " + failed);
        if (failed > 0) {
            for (String f : failures) System.out.println("  FAILED: " + f);
            System.exit(1);
        }
    }

    // ------------------------------------------------------------------ asserts

    private static void check(boolean cond, String name) {
        if (cond) {
            passed++;
            System.out.println("ok   " + name);
        } else {
            failed++;
            failures.add(name);
            System.out.println("FAIL " + name);
        }
    }

    private static void checkEq(Object expected, Object actual, String name) {
        boolean eq = expected == null ? actual == null : expected.equals(actual);
        if (eq) {
            passed++;
            System.out.println("ok   " + name);
        } else {
            failed++;
            failures.add(name);
            System.out.println("FAIL " + name + "  expected=[" + expected + "] actual=[" + actual + "]");
        }
    }

    // ----------------------------------------------------------------- MiniJson

    private static void testMiniJson() {
        Map<String, Object> m = new java.util.HashMap<String, Object>();
        m.put("a", "hello \"quotes\" & amps\nnew\u00E9");
        List<Object> list = new ArrayList<Object>();
        list.add(42L);
        list.add("x");
        list.add(Boolean.TRUE);
        list.add(null);
        m.put("l", list);
        String json = MiniJson.write(m);
        Object back = MiniJson.parse(json);
        Map<String, Object> m2 = (Map<String, Object>) back;
        checkEq("hello \"quotes\" & amps\nnewé", m2.get("a"), "MiniJson string round-trip");
        List<Object> l2 = (List<Object>) m2.get("l");
        checkEq(42L, l2.get(0), "MiniJson long round-trip");
        checkEq(Boolean.TRUE, l2.get(2), "MiniJson bool round-trip");
        check(l2.get(3) == null, "MiniJson null round-trip");

        Map<String, Object> nested = MiniJson.parseObject("{\"k\":[{\"n\":1}]}");
        check(nested.get("k") instanceof List, "MiniJson nested parse");
        checkEq(1L, MiniJson.lng((Map<String, Object>) ((List<?>) nested.get("k")).get(0), "n"), "MiniJson nested value");
    }

    // -------------------------------------------------------------- DateParser

    private static void testDateParser() {
        long t = DateParser.parse("Thu, 31 Dec 2026 00:00:00 +0300");
        check(t > 0, "DateParser RFC822 +0300");
        java.util.Calendar c = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"));
        c.setTimeInMillis(t);
        checkEq(2026, c.get(java.util.Calendar.YEAR), "DateParser year");
        checkEq(12, c.get(java.util.Calendar.MONTH) + 1, "DateParser month");

        check(DateParser.parse("2026-12-31T09:11:18Z") > 0, "DateParser ISO Z");
        check(DateParser.parse("2026-12-31T09:11:18+0000") > 0, "DateParser ISO +0000");
        check(DateParser.parse("2026-12-31T09:11:18.123Z") > 0, "DateParser ISO millis");
        check(DateParser.parse("2026-12-31 09:11:18") > 0, "DateParser space form");
        check(DateParser.parse("2026-12-31") > 0, "DateParser date only");
        check(DateParser.parse("31 Dec 2026 12:00:00 GMT") > 0, "DateParser GMT name");
        check(DateParser.parse("garbage") == 0, "DateParser garbage");
        check(DateParser.parse("") == 0, "DateParser empty");
        check(DateParser.parse(null) == 0, "DateParser null");
    }

    // ---------------------------------------------------------------- HtmlUtil

    private static void testHtmlUtil() {
        String cbr = "Австралийский доллар - 53,89\nАзербайджанский манат - 48,83\nЕвро - 88,50";
        check(HtmlUtil.isPlainTextContent(cbr), "HtmlUtil CBR description is plain text");
        check(!HtmlUtil.isPlainTextContent("<p>hello</p>"), "HtmlUtil html is not plain text");
        check(HtmlUtil.isPlainTextContent("5 < 10 and more"), "HtmlUtil bare < is still plain text");
        check(!HtmlUtil.isPlainTextContent("<b>bold</b>"), "HtmlUtil tag means markup");

        checkEq("Курсы & «валют» — ok", HtmlUtil.unescapeHtml("Курсы &amp; &laquo;валют&raquo; &mdash; ok"), "HtmlUtil unescape entities");
        checkEq("a b c", HtmlUtil.stripHtml("<p>a</p><br>\n  b  <script>x</script>c"), "HtmlUtil stripHtml");
        checkEq("&x&", HtmlUtil.unescapeHtml(HtmlUtil.reescapeAmps("&x&")), "HtmlUtil reescape bare amp round-trip");
        checkEq("&nbsp;", HtmlUtil.reescapeAmps("&nbsp;"), "HtmlUtil reescape keeps entities");
        checkEq("1.0 KB", HtmlUtil.formatBytes(1024), "HtmlUtil formatBytes KB");
        check(HtmlUtil.formatBytes(5 * 1024 * 1024).endsWith("MB"), "HtmlUtil formatBytes MB");
    }

    // ------------------------------------------------------------ XmlSanitizer

    private static void testXmlSanitizer() {
        checkEq("<rss>&#65;</rss>", XmlSanitizer.sanitize("<rss>&#65;</rss>"), "Sanitizer keeps numeric refs");
        checkEq("<rss>a &amp; b</rss>", XmlSanitizer.sanitize("<rss>a & b</rss>"), "Sanitizer fixes bare &");
        String dropped = XmlSanitizer.sanitize("<rss>a &foobar; b</rss>");
        check(dropped != null && !dropped.contains("foobar"), "Sanitizer drops unknown entity");
        checkEq("<rss>a\u00A0b</rss>".replace("\u00A0", "&#160;"), XmlSanitizer.sanitize("<rss>a&nbsp;b</rss>"), "Sanitizer rewrites nbsp");
        checkEq("<rss>a&amp;b</rss>", XmlSanitizer.sanitize("\uFEFF<rss>a&amp;b</rss>"), "Sanitizer strips BOM");
        checkEq("<rss><![CDATA[a & b]]></rss>", XmlSanitizer.sanitize("<rss><![CDATA[a & b]]></rss>"), "Sanitizer keeps CDATA verbatim");
        checkEq("<rss>x</rss>", XmlSanitizer.sanitize("<rss>x\u0001</rss>"), "Sanitizer drops control char");
        checkEq("<rss><item>x</item></rss>", XmlSanitizer.sanitize("<rss><item>x"), "Sanitizer closes truncated tags");
        checkEq("<rss><a><b>x</b></a></rss>", XmlSanitizer.sanitize("<rss><a><b>x"), "Sanitizer closes nested");
        checkEq("<rss>x</rss>", XmlSanitizer.sanitize("Warning: blah\n<rss>x</rss>"), "Sanitizer strips junk prefix");
    }

    // ------------------------------------------------- FeedParser: real feeds

    private static byte[] readTestFile(String path) throws IOException {
        File f = new File(path);
        if (!f.exists()) return null;
        return Files.readAllBytes(f.toPath());
    }

    /** The real https://cbr.ru/rss/RssCurrency document (BOM, multiline description). */
    private static void testFeedParserCbrRealBytes() throws IOException {
        byte[] data = readTestFile("test-data/cbr.xml");
        if (data == null) {
            check(false, "CBR fixture missing");
            return;
        }
        FeedParser.Result r = FeedParser.parse(data, "https://cbr.ru/rss/RssCurrency");
        check(r.ok(), "CBR parses (original app's NSXMLParserErrorDomain bug)");
        if (!r.ok()) return;
        checkEq("Курсы валют", r.feed.title, "CBR title");
        checkEq(1, r.feed.items.size(), "CBR item count");
        FeedItem it = r.feed.items.get(0);
        checkEq("Курсы валют на 31.12.2026", it.title, "CBR item title");
        check(it.summary.contains("\n"), "CBR description keeps line breaks");
        check(it.summary.startsWith("Австралийский доллар"), "CBR first currency line");
        check(it.summary.contains("Евро - 88,50"), "CBR euro line");
        check(it.publishDate > 0, "CBR pubDate parsed");
        check(it.link.startsWith("https://www.cbr.ru/currency_base/daily"), "CBR link");
        Object cat = it.extraData.get("category");
        checkEq("currency", cat, "CBR category in extraData");
        check(HtmlUtil.isPlainTextContent(it.summary), "CBR content detected as plain text");
        check(r.feed.siteURL != null && r.feed.siteURL.contains("cbr.ru"), "CBR site URL");
    }

    /**
     * zoneofgames-style feed: minimal RSS 2.0 without namespaces, short
     * channel title, numeric character references, CDATA links - the
     * combination that the original app refused to add.
     */
    private static void testFeedParserZoneOfGamesStyle() {
        String title = "Русификаторы";
        StringBuilder sb = new StringBuilder();
        for (char ch : title.toCharArray()) sb.append("&#x").append(Integer.toHexString(ch)).append(';');
        String xml =
                "<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>" + sb
                        + "</title><link>https://forum.zoneofgames.ru/discover/22/</link>"
                        + "<description>Zone of Games Forum - " + sb + "</description>"
                        + "<language>en</language>"
                        + "<item><title>Final Fantasy 13</title>"
                        + "<link><![CDATA[https://forum.zoneofgames.ru/topic/32955-final-fantasy-13/?do=findComment&comment=1359794]]></link>"
                        + "<description>&#x41C;&#x43E;&#x436;&#x43D;&#x43E;. &#x41D;&#x430;&#x434;&#x43E; &#x437;&#x430;&#x440;&#x435;&#x433;&#x438;&#x441;&#x442;&#x440;&#x438;&#x440;&#x43E;&#x432;&#x430;&#x442;&#x44C;&#x441;&#x44F;.</description>"
                        + "<pubDate>Thu, 31 Dec 2026 09:11:18 +0000</pubDate></item>"
                        + "<item><title><![CDATA[Ys I & II Chronicles+]]></title>"
                        + "<link><![CDATA[https://forum.zoneofgames.ru/topic/75324-ys-i-ii-chronicles/?do=findComment&comment=1359793]]></link>"
                        + "<description>@Himick Спасибо за подарок</description>"
                        + "<pubDate>Thu, 31 Dec 2026 09:08:07 +0000</pubDate></item>"
                        + "</channel></rss>";
        FeedParser.Result r = FeedParser.parse(xml.getBytes(Charset.forName("UTF-8")),
                "https://forum.zoneofgames.ru/discover/22.xml/");
        check(r.ok(), "zoneofgames-style feed parses");
        if (!r.ok()) return;
        checkEq("Русификаторы", r.feed.title, "zoneofgames short channel title decoded");
        checkEq(2, r.feed.items.size(), "zoneofgames items");
        FeedItem first = r.feed.items.get(0);
        checkEq("Final Fantasy 13", first.title, "zoneofgames first title");
        check(first.link.contains("do=findComment&comment=1359794"), "zoneofgames CDATA link with & decoded");
        checkEq("Можно. Надо зарегистрироваться.", first.summary, "zoneofgames numeric entity description");
        check(first.publishDate > 0, "zoneofgames pubDate");
        FeedItem second = r.feed.items.get(1);
        checkEq("Ys I & II Chronicles+", second.title, "zoneofgames CDATA title");
    }

    private static void testFeedParserAtom() {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<feed xmlns=\"http://www.w3.org/2005/Atom\">"
                + "<title>Example Atom</title>"
                + "<subtitle>atom subtitle</subtitle>"
                + "<link href=\"https://example.com/\" rel=\"alternate\"/>"
                + "<link href=\"https://example.com/feed.xml\" rel=\"self\"/>"
                + "<id>urn:uuid:1234</id>"
                + "<updated>2026-12-30T18:00:00Z</updated>"
                + "<entry>"
                + "<title type=\"html\">Atom &amp; entry</title>"
                + "<link rel=\"alternate\" href=\"https://example.com/posts/1\"/>"
                + "<link rel=\"enclosure\" type=\"audio/mpeg\" length=\"123456\" href=\"https://example.com/a.mp3\"/>"
                + "<id>urn:uuid:e1</id>"
                + "<published>2026-12-30T10:00:00Z</published>"
                + "<updated>2026-12-30T12:00:00Z</updated>"
                + "<author><name>Alice Example</name></author>"
                + "<summary>Short summary</summary>"
                + "<content type=\"html\">&lt;p&gt;Full &amp;lt;content&amp;gt; body&lt;/p&gt;</content>"
                + "</entry></feed>";
        FeedParser.Result r = FeedParser.parse(xml.getBytes(Charset.forName("UTF-8")), "https://example.com/feed.xml");
        check(r.ok(), "Atom feed parses");
        if (!r.ok()) return;
        checkEq("Example Atom", r.feed.title, "Atom title");
        checkEq("https://example.com/", r.feed.siteURL, "Atom alternate link");
        checkEq("atom subtitle", r.feed.feedDescription, "Atom subtitle");
        checkEq(1, r.feed.items.size(), "Atom entry count");
        FeedItem it = r.feed.items.get(0);
        checkEq("Atom & entry", it.title, "Atom entry title");
        checkEq("https://example.com/posts/1", it.link, "Atom entry link");
        checkEq("Alice Example", it.author, "Atom author name");
        checkEq("https://example.com/a.mp3", it.enclosureURL, "Atom enclosure link");
        check(it.publishDate > 0, "Atom published date");
        check(it.content != null && it.content.contains("content"), "Atom content decoded");
    }

    private static void testFeedParserRdf() {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\" "
                + "xmlns=\"http://purl.org/rss/1.0/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">"
                + "<channel rdf:about=\"https://ex.com/\"><title>RDF Feed</title>"
                + "<link>https://ex.com/</link><description>old school</description></channel>"
                + "<item rdf:about=\"https://ex.com/1\"><title>RDF Item</title>"
                + "<link>https://ex.com/1</link>"
                + "<description>rss 1.0 body</description>"
                + "<dc:creator>Bob</dc:creator>"
                + "<dc:date>2026-12-29T10:00:00Z</dc:date></item></rdf:RDF>";
        FeedParser.Result r = FeedParser.parse(xml.getBytes(Charset.forName("UTF-8")), "https://ex.com/rss");
        check(r.ok(), "RDF feed parses");
        if (!r.ok()) return;
        checkEq("RDF Feed", r.feed.title, "RDF channel title");
        checkEq(1, r.feed.items.size(), "RDF item count");
        FeedItem it = r.feed.items.get(0);
        checkEq("RDF Item", it.title, "RDF item title");
        checkEq("Bob", it.author, "RDF dc:creator");
        check(it.publishDate > 0, "RDF dc:date parsed");
    }

    private static void testFeedParserMalformedAmpersand() {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<rss version=\"2.0\"><channel><title>Amp feed</title>"
                + "<item><title>Query link</title>"
                + "<link>https://example.com/page?a=1&b=2&c=3</link>"
                + "<description>desc</description></item></channel></rss>";
        FeedParser.Result r = FeedParser.parse(xml.getBytes(Charset.forName("UTF-8")), "https://example.com/rss");
        check(r.ok(), "Feed with bare & in link parses (strict XML would fail)");
        if (r.ok()) {
            checkEq("https://example.com/page?a=1&b=2&c=3", r.feed.items.get(0).link, "Bare & link decoded");
        }
    }

    private static void testFeedParserNbspEntity() {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<rss version=\"2.0\"><channel><title>Entity feed</title>"
                + "<item><title>Non&nbsp;breaking &mdash; text</title>"
                + "<description>Line1&nbsp;&ndash; ok</description></item></channel></rss>";
        FeedParser.Result r = FeedParser.parse(xml.getBytes(Charset.forName("UTF-8")), "https://example.com/rss2");
        check(r.ok(), "Feed with undeclared HTML entities parses (the NSXMLParser failure)");
        if (r.ok()) {
            checkEq("Non\u00A0breaking — text", r.feed.items.get(0).title, "nbsp/mdash decoded");
        }
    }

    private static void testFeedParserTruncated() {
        String full = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<rss version=\"2.0\"><channel><title>Trunc feed</title>"
                + "<item><title>Item 1</title><link>https://x.com/1</link><description>one</description></item>"
                + "<item><title>Item 2</title><link>https://x.com/2</link><description>two</description></item>"
                + "<item><title>Item 3</title><link>https://x.com/3</link><description>three</description></item>";
        FeedParser.Result r = FeedParser.parse(full.getBytes(Charset.forName("UTF-8")), "https://x.com/rss");
        check(r.ok(), "Truncated feed salvages items");
        if (r.ok()) {
            check(r.feed.items.size() >= 2, "Truncated feed kept complete items, got " + r.feed.items.size());
            checkEq("Item 2", r.feed.items.get(1).title, "Truncated feed second item");
        }
    }

    private static void testFeedParserUtf16Bom() {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<rss version=\"2.0\"><channel><title>UTF16 feed</title>"
                + "<item><title>Юникод заголовок</title><description>тест</description></item>"
                + "</channel></rss>";
        // encode UTF-16LE with BOM
        byte[] body = xml.getBytes(Charset.forName("UTF-16LE"));
        byte[] bom = new byte[]{(byte) 0xFF, (byte) 0xFE};
        byte[] all = new byte[bom.length + body.length];
        System.arraycopy(bom, 0, all, 0, 2);
        System.arraycopy(body, 0, all, 2, body.length);
        FeedParser.Result r = FeedParser.parse(all, "https://u16.com/rss");
        check(r.ok(), "UTF-16LE BOM feed parses");
        if (r.ok()) {
            checkEq("Юникод заголовок", r.feed.items.get(0).title, "UTF-16 title");
        }
    }

    private static void testFeedParserWindows1251() {
        String xml = "<?xml version=\"1.0\" encoding=\"windows-1251\"?>"
                + "<rss version=\"2.0\"><channel><title>Русская лента</title>"
                + "<item><title>Новость про волны</title><description>Текст в кодировке</description></item>"
                + "</channel></rss>";
        byte[] data = xml.getBytes(Charset.forName("windows-1251"));
        FeedParser.Result r = FeedParser.parse(data, "https://cp1251.com/rss");
        check(r.ok(), "windows-1251 feed parses");
        if (r.ok()) {
            checkEq("Русская лента", r.feed.title, "windows-1251 title");
            checkEq("Новость про волны", r.feed.items.get(0).title, "windows-1251 item title");
        }
    }

    private static void testFeedParserEnclosuresAndExtraData() {
        String xml = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
                + "<rss version=\"2.0\" xmlns:media=\"http://search.yahoo.com/mrss/\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">"
                + "<channel><title>Media feed</title>"
                + "<item><title>Rich item</title>"
                + "<link>https://m.com/1</link>"
                + "<guid isPermaLink=\"false\">guid-123</guid>"
                + "<enclosure url=\"https://m.com/pod.mp3\" type=\"audio/mpeg\" length=\"999\"/>"
                + "<media:thumbnail url=\"https://m.com/thumb.jpg\"/>"
                + "<media:content url=\"https://m.com/pic.png\" type=\"image/png\" medium=\"image\"/>"
                + "<category>news</category><category>tech</category>"
                + "<dc:creator>Carol</dc:creator>"
                + "<custom:tag xmlns:custom=\"http://x.com/\">custom value</custom:tag>"
                + "</item></channel></rss>";
        FeedParser.Result r = FeedParser.parse(xml.getBytes(Charset.forName("UTF-8")), "https://m.com/rss");
        check(r.ok(), "Media feed parses");
        if (!r.ok()) return;
        FeedItem it = r.feed.items.get(0);
        checkEq("https://m.com/thumb.jpg", it.thumbnailURL, "media:thumbnail wins as thumbnail");
        checkEq("https://m.com/pod.mp3", it.enclosureURL, "enclosure URL");
        checkEq("audio/mpeg", it.enclosureType, "enclosure type");
        checkEq(999L, it.enclosureLength, "enclosure length");
        checkEq("guid-123", it.identifier, "guid");
        checkEq("Carol", it.author, "dc:creator author");
        Object cats = it.extraData.get("category");
        check(cats instanceof List && ((List<?>) cats).size() == 2, "multiple categories collected as list");
        checkEq("custom value", it.extraData.get("custom:tag"), "custom namespaced tag kept");
        checkEq("https://m.com/pic.png", it.extraData.get("media:content[@url]"), "element attributes captured");
        Object catAttr = it.extraData.get("guid[@isPermaLink]");
        checkEq("false", catAttr, "guid attribute captured");
    }

    private static void testFeedParserHtmlPage() {
        String html = "<!DOCTYPE html><html><head><title>Just a page</title></head>"
                + "<body><h1>Not a feed</h1></body></html>";
        FeedParser.Result r = FeedParser.parse(html.getBytes(Charset.forName("UTF-8")), "https://page.com/");
        check(!r.ok(), "HTML page rejected as feed");
        check(r.error != null && r.error.contains("RSS"), "Not-a-feed error message");
    }

    // ------------------------------------------------------------- FeedStore

    private static File tempDir(String name) throws IOException {
        File dir = Files.createTempDirectory(name).toFile();
        return dir;
    }

    private static void testFeedStorePersistence() throws Exception {
        File dir = tempDir("rnstore");
        // empty feed list so defaults are not populated
        FileOutputStream out = new FileOutputStream(new File(dir, "feeds.json"));
        out.write("[]".getBytes("UTF-8"));
        out.close();

        FeedStore store = new FeedStore(dir);
        checkEq(0, store.feedCount(), "Store loads empty list");

        Feed f = new Feed("https://t.com/rss", "Title T");
        FeedItem a = new FeedItem();
        a.identifier = "i1";
        a.title = "Alpha";
        a.isRead = true;
        a.isFavorite = true;
        a.publishDate = System.currentTimeMillis();
        a.extraData.put("custom", "v1");
        f.items.add(a);
        // direct mutation is not public API; emulate what refresh does
        java.lang.reflect.Field field = FeedStore.class.getDeclaredField("feeds");
        // instead use addFeed-style access through toJsonObject round trip:
        Feed reparsed = Feed.fromJsonObject(MiniJson.parse(MiniJson.write(f.toJsonObject())));
        checkEq("Title T", reparsed.title, "Feed JSON round-trip");
        checkEq(1, reparsed.items.size(), "Feed items round-trip");
        check(reparsed.items.get(0).isRead && reparsed.items.get(0).isFavorite, "Read/starred round-trip");
        checkEq("v1", reparsed.items.get(0).extraData.get("custom"), "extraData round-trip");

        // merge preserves state
        FeedItem fresh = new FeedItem();
        fresh.identifier = "i1";
        fresh.title = "Alpha v2";
        fresh.publishDate = System.currentTimeMillis();
        Feed mergeTarget = new Feed("https://t.com/rss", "Title T");
        mergeTarget.items.add(a);
        mergeTarget.mergeItems(new ArrayList<FeedItem>() {{ add(fresh); }}, 50);
        checkEq(1, mergeTarget.items.size(), "merge keeps single item");
        check(mergeTarget.items.get(0).isRead && mergeTarget.items.get(0).isFavorite, "merge preserves read/starred");
        checkEq("Alpha v2", mergeTarget.items.get(0).title, "merge takes fresh title");

        // max items cap
        Feed capped = new Feed("https://c.com/rss", "C");
        for (int i = 0; i < 10; i++) {
            FeedItem it = new FeedItem();
            it.identifier = "n" + i;
            it.publishDate = 1000L * (i + 1);
            capped.items.add(it);
        }
        List<FeedItem> freshItems = new ArrayList<FeedItem>();
        for (int i = 10; i < 15; i++) {
            FeedItem it = new FeedItem();
            it.identifier = "n" + i;
            it.publishDate = 1000L * (i + 1);
            freshItems.add(it);
        }
        capped.mergeItems(freshItems, 12);
        checkEq(12, capped.items.size(), "merge caps at maxItems");
        checkEq("n14", capped.items.get(0).identifier, "merge sorts newest first");

        // purge: old items removed, starred kept
        Feed old = new Feed("https://o.com/rss", "O");
        long now = System.currentTimeMillis();
        FeedItem oldPlain = new FeedItem();
        oldPlain.identifier = "old-plain";
        oldPlain.publishDate = now - 40L * 86400000;
        FeedItem oldStarred = new FeedItem();
        oldStarred.identifier = "old-starred";
        oldStarred.publishDate = now - 40L * 86400000;
        oldStarred.isFavorite = true;
        old.items.add(oldPlain);
        old.items.add(oldStarred);
        List<FeedItem> toPurge = new ArrayList<FeedItem>(old.items);
        java.lang.reflect.Field feedsField = FeedStore.class.getDeclaredField("feeds");
        // purge via store:
        FeedStore purgeStore = new FeedStore(dir) {
        };
        // put feed into store through the JSON file:
        String json = MiniJson.write(new ArrayList<Object>() {{
            add(old.toJsonObject());
        }});
        FileOutputStream o2 = new FileOutputStream(new File(dir, "feeds.json"));
        o2.write(json.getBytes("UTF-8"));
        o2.close();
        FeedStore store2 = new FeedStore(dir);
        store2.setRetentionDays(30);
        checkEq(1, store2.feedCount(), "Store reloads persisted feed");
        store2.purgeOldArticles();
        Feed reloaded = store2.feeds().get(0);
        checkEq(1, reloaded.items.size(), "purge drops old, keeps starred");
        checkEq("old-starred", reloaded.items.get(0).identifier, "starred survivor is the starred one");
    }

    // ------------------------------------------------------ local HTTP server

    private static final String LOCAL_FEED = "<?xml version=\"1.0\" encoding=\"utf-8\"?>"
            + "<rss version=\"2.0\"><channel><title>Local Test Feed</title>"
            + "<item><title>Local item A</title><link>http://localhost/a</link>"
            + "<description>first</description><pubDate>Wed, 30 Dec 2026 10:00:00 +0000</pubDate></item>"
            + "<item><title>Local item B</title><link>http://localhost/b</link>"
            + "<description>second</description><pubDate>Thu, 31 Dec 2026 11:00:00 +0000</pubDate></item>"
            + "</channel></rss>";

    private static void testFeedStoreWithLocalServer() throws Exception {
        HttpServer server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        final AtomicInteger hits = new AtomicInteger();
        server.createContext("/feed.xml", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                hits.incrementAndGet();
                byte[] body = LOCAL_FEED.getBytes("UTF-8");
                ex.getResponseHeaders().set("Content-Type", "text/xml; charset=utf-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        // a page that links to the feed (for discovery)
        server.createContext("/page.html", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] body = ("<html><head>"
                        + "<link rel=\"alternate\" type=\"application/rss+xml\" title=\"Local Test Feed\" href=\"/feed.xml\">"
                        + "</head><body>hello</body></html>").getBytes("UTF-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        int port = server.getAddress().getPort();
        String base = "http://127.0.0.1:" + port;

        File dir = tempDir("rnhttp");
        FileOutputStream out = new FileOutputStream(new File(dir, "feeds.json"));
        out.write("[]".getBytes("UTF-8"));
        out.close();

        final FeedStore store = new FeedStore(dir);
        store.setNetworkTimeout(5);

        // refreshAll on an empty store: must report "not started" so the UI
        // never shows a spinner that cannot finish.
        check(!store.refreshAll(null), "refreshAll returns false on empty store");

        // addFeed: must fetch, parse and store
        final CountDownLatch latch = new CountDownLatch(1);
        final List<Boolean> results = new ArrayList<Boolean>();
        store.addFeed(base + "/feed.xml", null, "Test", new FeedStore.Callback<FeedStore.AddResult>() {
            @Override
            public void onResult(FeedStore.AddResult result) {
                results.add(result.feed != null);
                latch.countDown();
            }
        });
        latch.await(10, TimeUnit.SECONDS);
        check(results.size() == 1 && results.get(0), "addFeed fetches and stores local feed");
        checkEq(1, store.feedCount(), "store has one feed");
        Feed added = store.feeds().get(0);
        checkEq("Local Test Feed", added.title, "addFeed picked parsed title (title was empty)");
        checkEq(2, added.items.size(), "addFeed parsed both items");

        // duplicate add returns existing
        final CountDownLatch latch2 = new CountDownLatch(1);
        store.addFeed(base + "/feed.xml", "Other", "T", new FeedStore.Callback<FeedStore.AddResult>() {
            @Override
            public void onResult(FeedStore.AddResult result) {
                results.add(result.feed == added);
                latch2.countDown();
            }
        });
        latch2.await(10, TimeUnit.SECONDS);
        check(results.size() == 2 && results.get(1), "duplicate addFeed returns the same feed");

        // mark read + favorite, then refresh and check preservation
        FeedItem itemA = added.items.get(0);
        store.markItemRead(itemA, true);
        store.toggleFavorite(itemA);
        final CountDownLatch latch3 = new CountDownLatch(1);
        store.refreshFeed(added, false, new FeedStore.Callback<Boolean>() {
            @Override
            public void onResult(Boolean ok) {
                results.add(ok);
                latch3.countDown();
            }
        });
        latch3.await(10, TimeUnit.SECONDS);
        check(results.size() == 3 && results.get(2), "refreshFeed succeeds");
        FeedItem after = added.items.get(0);
        check(after.isRead && after.isFavorite, "refresh preserves read/starred state");

        // unread + starred smart views
        check(store.totalUnreadCount() >= 1, "unread counting works");
        store.flushPendingSaves();
        FeedStore reloaded = new FeedStore(dir);
        checkEq(1, reloaded.feedCount(), "persistence survives reload");
        checkEq(2, reloaded.feeds().get(0).items.size(), "items survive reload");
        check(reloaded.feeds().get(0).unreadCount() <= 1, "read state survives reload");

        // 404 error path
        final CountDownLatch latch4 = new CountDownLatch(1);
        store.addFeed(base + "/missing.xml", null, null, new FeedStore.Callback<FeedStore.AddResult>() {
            @Override
            public void onResult(FeedStore.AddResult result) {
                results.add(result.error != null);
                latch4.countDown();
            }
        });
        latch4.await(10, TimeUnit.SECONDS);
        check(results.size() == 4 && results.get(3), "addFeed reports HTTP error");

        server.stop(0);
    }

    // ----------------------------------------------------------- Http behavior

    private static void testHttpGzipAndRedirect() throws Exception {
        HttpServer server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.createContext("/gzip.xml", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                GZIPOutputStream gz = new GZIPOutputStream(buf);
                gz.write(LOCAL_FEED.getBytes("UTF-8"));
                gz.close();
                byte[] body = buf.toByteArray();
                ex.getResponseHeaders().set("Content-Encoding", "gzip");
                ex.getResponseHeaders().set("Content-Type", "text/xml");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.createContext("/moved.xml", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                ex.getResponseHeaders().set("Location", "/gzip.xml");
                ex.sendResponseHeaders(301, -1);
                ex.close();
            }
        });
        server.start();
        int port = server.getAddress().getPort();
        String base = "http://127.0.0.1:" + port;

        Http.Response gz = Http.get(base + "/gzip.xml", 5);
        check(gz.error == null && gz.status == 200, "gzip response ok");
        FeedParser.Result parsed = FeedParser.parse(gz.body, base + "/gzip.xml");
        check(parsed.ok() && parsed.feed.items.size() == 2, "gzip body parses as feed");

        Http.Response moved = Http.get(base + "/moved.xml", 5);
        check(moved.error == null && moved.status == 200, "redirect followed (301 with relative Location)");

        server.stop(0);
    }

    // ---------------------------------------------------- feed reordering

    /** moveFeed must persist the new order (the reorder mode depends on it). */
    private static void testFeedStoreReordering() throws Exception {
        File dir = tempDir("rnreorder");
        StringBuilder json = new StringBuilder("[");
        String[] urls = {"https://a.example/rss", "https://b.example/rss", "https://c.example/rss"};
        for (int i = 0; i < urls.length; i++) {
            if (i > 0) json.append(",");
            json.append(MiniJson.write(new Feed(urls[i], "Feed " + i).toJsonObject()));
        }
        json.append("]");
        FileOutputStream out = new FileOutputStream(new File(dir, "feeds.json"));
        out.write(json.toString().getBytes("UTF-8"));
        out.close();

        FeedStore store = new FeedStore(dir);
        checkEq(3, store.feedCount(), "reorder: three feeds loaded");
        checkEq(urls[0], store.feeds().get(0).url, "reorder: initial order A,B,C");

        // moveFeed(1, 0): B jumps to the front.
        store.moveFeed(1, 0);
        store.flushPendingSaves();

        FeedStore reloaded = new FeedStore(dir);
        checkEq(urls[1], reloaded.feeds().get(0).url, "reorder: B now first");
        checkEq(urls[0], reloaded.feeds().get(1).url, "reorder: A now second");
        checkEq(urls[2], reloaded.feeds().get(2).url, "reorder: C stays third");

        // moveFeed(0, 2): B sinks to the end.
        reloaded.moveFeed(0, 2);
        reloaded.flushPendingSaves();
        FeedStore again = new FeedStore(dir);
        checkEq(urls[0], again.feeds().get(0).url, "reorder: A first after sinking B");
        checkEq(urls[1], again.feeds().get(2).url, "reorder: B last after sinking");

        // Out-of-range moves are ignored, not crashes.
        again.moveFeed(-1, 0);
        again.moveFeed(0, 99);
        checkEq(3, again.feedCount(), "reorder: invalid moves ignored");
    }

    // ------------------------------------------------------------- discovery

    private static void testFeedDiscovery() throws Exception {
        HttpServer server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.createContext("/feed.xml", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] body = LOCAL_FEED.getBytes("UTF-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.createContext("/site/", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] body = ("<html><head><link rel=\"alternate\" type=\"application/rss+xml\" "
                        + "title=\"Local Test Feed\" href=\"../feed.xml\"></head><body>page</body></html>")
                        .getBytes("UTF-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        int port = server.getAddress().getPort();
        String base = "http://127.0.0.1:" + port;

        List<FeedDiscovery.Discovered> direct = FeedDiscovery.discoverSync(base + "/feed.xml", 5);
        check(direct.size() == 1 && direct.get(0).title.equals("Local Test Feed"), "discovery: direct feed URL");

        List<FeedDiscovery.Discovered> fromPage = FeedDiscovery.discoverSync(base + "/site/", 5);
        check(fromPage.size() >= 1 && fromPage.get(0).url.endsWith("/feed.xml"), "discovery: link tag on page");

        server.stop(0);
    }

    // ------------------------------------------------------------- readability

    private static void testReadability() {
        String html = "<html><head><title>Page title</title>"
                + "<meta property=\"og:image\" content=\"/img/lead.jpg\"></head>"
                + "<body><nav>nav junk</nav><article>"
                + "<p>This is the first paragraph with plenty of text to keep it.</p>"
                + "<p>Short.</p>"
                + "<p>Second paragraph also long enough to be kept as real content here.</p>"
                + "</article><footer>footer</footer></body></html>";
        Readability.Article art = Readability.extract(html, "https://example.com/story");
        checkEq("Page title", art.title, "Readability title");
        checkEq("https://example.com/img/lead.jpg", art.leadImageURL, "Readability lead image resolved");
        check(art.contentHTML.contains("first paragraph"), "Readability keeps long paragraphs");
        check(!art.contentHTML.contains("Short."), "Readability drops tiny paragraphs");
        check(!art.contentHTML.contains("nav junk"), "Readability drops nav");
    }
}
