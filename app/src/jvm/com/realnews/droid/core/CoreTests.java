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
        FeedStore.pinnedEnsureEnabled = false; // re-enabled inside the pinned test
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
        testFaviconResolver();
        testImageScore();
        testCollectCandidates();
        testFaviconResolutionFlow();
        testIconQualitySelection();
        testStripTargetBlank();
        testPinnedFeed();
        testNewCountOnRefresh();
        testPurgeDuringRefresh();
        testNewCountIgnoresRetentionRelist();
        testFeedExportImport();
        testParallelRefreshNotifiesPerFeed();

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

    // -------------------------------------------------------- favicon resolver

    private static void testFaviconResolver() throws Exception {
        String html = "<html><head>"
                + "<link rel=\"stylesheet\" href=\"/main.css\">"
                + "<link rel=\"apple-touch-icon\" href=\"/img/touch180.png\">"
                + "<link rel=\"shortcut icon\" href=\"/bitrix/templates/klg/favicon.ico\">"
                + "<link rel=\"icon\" type=\"image/png\" href=\"img/favicon-32.png\">"
                + "</head><body>site</body></html>";
        String found = FaviconResolver.findIconLinkInHtml(html, "https://www.klgd.ru/ru/");
        checkEq("https://www.klgd.ru/img/touch180.png", found,
                "favicon: 180px apple-touch beats the 32px rel=icon (quality first)");

        String onlyTouch = "<head><link rel=\"apple-touch-icon\" href=\"/touch.png\"></head>";
        checkEq("https://www.klgd.ru/touch.png",
                FaviconResolver.findIconLinkInHtml(onlyTouch, "https://www.klgd.ru/"),
                "favicon: apple-touch-icon fallback when no rel=icon");

        String none = "<head><link rel=\"stylesheet\" href=\"/a.css\"></head>";
        check(FaviconResolver.findIconLinkInHtml(none, "https://x.com/") == null,
                "favicon: no icon link -> null");

        String dataOnly = "<head><link rel=\"icon\" href=\"data:image/png;base64,AAAA\"></head>";
        check(FaviconResolver.findIconLinkInHtml(dataOnly, "https://x.com/") == null,
                "favicon: data: URIs are ignored");

        String badIconHref = "<head><link rel=\"icon\" href=\"/style.css\"></head>";
        check(FaviconResolver.findIconLinkInHtml(badIconHref, "https://x.com/") == null,
                "favicon: non-image href rejected");

        // The exact klgd.ru declaration (reported from a real device): a
        // custom file name deep under /bitrix/templates/.
        String klgd = "<head>"
                + "<link rel=\"icon\" href=\"/bitrix/templates/gos_modern_blue_kg/favicon_klgd.png\">"
                + "</head>";
        checkEq("https://www.klgd.ru/bitrix/templates/gos_modern_blue_kg/favicon_klgd.png",
                FaviconResolver.findIconLinkInHtml(klgd, "https://www.klgd.ru/"),
                "favicon: klgd.ru custom file name resolves");

        // No standard rel at all: the last-resort scan still extracts the
        // favicon-like URL from anywhere in the page code.
        String noRel = "<head>"
                + "<link rel=\"preload\" as=\"image\" href=\"/bitrix/templates/x/favicon_klgd.png\">"
                + "</head>";
        checkEq("https://www.klgd.ru/bitrix/templates/x/favicon_klgd.png",
                FaviconResolver.findIconLinkInHtml(noRel, "https://www.klgd.ru/"),
                "favicon: fallback scan finds URL without rel=icon");

        // An earlier good icon is not overwritten by a later junk one.
        String junkLast = "<head>"
                + "<link rel=\"icon\" href=\"/good.png\">"
                + "<link rel=\"icon\" href=\"/oops.css\">"
                + "</head>";
        checkEq("https://x.com/good.png",
                FaviconResolver.findIconLinkInHtml(junkLast, "https://x.com/"),
                "favicon: junk later declaration does not evict a good one");

        // Content sniffing: a "200 + HTML error page" answer must not pass
        // as an icon, real images must.
        check(FaviconResolver.looksLikeImageBytes(
                new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A}),
                "favicon: PNG magic accepted");
        check(FaviconResolver.looksLikeImageBytes(new byte[]{0, 0, 1, 0, 2, 0}),
                "favicon: ICO magic accepted");
        check(!FaviconResolver.looksLikeImageBytes("<html>404</html>".getBytes("UTF-8")),
                "favicon: HTML error page rejected");
        check(FaviconResolver.looksLikeImageBytes("<svg xmlns=\"a\"></svg>".getBytes("UTF-8")),
                "favicon: SVG accepted");
        check(!FaviconResolver.looksLikeImageBytes(new byte[]{1, 2, 3}),
                "favicon: tiny garbage rejected");

        // Host extraction for the mirror services.
        checkEq("www.klgd.ru", FaviconResolver.hostOf("https://www.klgd.ru/rss/index.php?rss=y"),
                "favicon: host from feed URL with query");
        checkEq("example.com", FaviconResolver.hostOf("https://example.com/"),
                "favicon: host from site URL");
        check(FaviconResolver.hostOf("not a url") == null, "favicon: host of garbage is null");

        // Mirror service candidates (production bases).
        java.util.List<String> candidates =
                FaviconResolver.serviceIconCandidates("www.klgd.ru");
        check(candidates.size() == 2
                        && candidates.get(0).equals("https://favicon.yandex.net/favicon/www.klgd.ru")
                        && candidates.get(1).equals("https://www.google.com/s2/favicons?domain=www.klgd.ru&sz=64"),
                "favicon: Yandex and Google mirror candidates built");
        check(FaviconResolver.serviceIconCandidates(null).isEmpty(),
                "favicon: no candidates without a host");
    }

    // ------------------------------------------- favicon resolution end-to-end

    /**
     * The full maybeResolveFeedIcon flow against a local server shaped like
     * klgd.ru: /favicon.ico fails, the site page declares a custom-named
     * icon. Also verifies the opposite case - a working /favicon.ico guess
     * is kept without touching the feed.
     */
    private static void testFaviconResolutionFlow() throws Exception {
        // A minimal PNG whose IHDR declares real dimensions, so the quality
        // resolver can measure it.
        final byte[] png = pngBytes(64, 64);

        // Server A: klgd.ru shape - favicon.ico 404, page declares an icon.
        HttpServer serverA = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        serverA.setExecutor(daemonHttpExecutor());
        serverA.createContext("/favicon.ico", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                ex.sendResponseHeaders(404, -1);
                ex.close();
            }
        });
        serverA.createContext("/bitrix/templates/gos_modern_blue_kg/favicon_klgd.png", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                ex.sendResponseHeaders(200, png.length);
                OutputStream os = ex.getResponseBody();
                os.write(png);
                os.close();
            }
        });
        serverA.createContext("/", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] body = ("<html><head>"
                        + "<link rel=\"icon\" href=\"/bitrix/templates/gos_modern_blue_kg/favicon_klgd.png\">"
                        + "</head><body>city hall</body></html>").getBytes("UTF-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        serverA.start();
        int portA = serverA.getAddress().getPort();

        File dir = tempDir("rnfavflow");
        Feed seed = new Feed("http://127.0.0.1:" + portA + "/rss/index.php?rss=y", "Klgd feed");
        seed.siteURL = "http://127.0.0.1:" + portA + "/";
        FileOutputStream seedOut = new FileOutputStream(new File(dir, "feeds.json"));
        List<Object> seedArr = new ArrayList<Object>();
        seedArr.add(seed.toJsonObject());
        seedOut.write(MiniJson.write(seedArr).getBytes("UTF-8"));
        seedOut.close();

        final FeedStore store = new FeedStore(dir);
        store.setNetworkTimeout(5);
        final Feed feed = store.feeds().get(0);
        check(feed.iconURL == null || feed.iconURL.length() == 0,
                "favicon flow: no declared icon at start");

        final CountDownLatch resolved = new CountDownLatch(1);
        store.addListener(new FeedStore.Listener() {
            @Override
            public void onFeedsChanged() {
            }

            @Override
            public void onFeedUpdated(Feed f) {
                if (f.iconURL != null && f.iconURL.length() > 0) resolved.countDown();
            }

            @Override
            public void onItemChanged(FeedItem it) {
            }
        });

        store.maybeResolveFeedIcon(feed);
        check(resolved.await(10, TimeUnit.SECONDS), "favicon flow: resolution completed");
        check(feed.iconURL != null
                        && feed.iconURL.endsWith("/bitrix/templates/gos_modern_blue_kg/favicon_klgd.png"),
                "favicon flow: HTML-declared custom icon saved");

        // The saved URL survives a reload.
        store.flushPendingSaves();
        FeedStore reloaded = new FeedStore(dir);
        check(reloaded.feeds().get(0).iconURL != null
                        && reloaded.feeds().get(0).iconURL.contains("favicon_klgd.png"),
                "favicon flow: resolved icon persisted");

        // Local "mirror service" standing in for Yandex/Google: serves a PNG
        // for any path below /mirror/. The resolver's service bases are
        // pointed at it for the rest of this test.
        HttpServer mirror = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        mirror.setExecutor(daemonHttpExecutor());
        mirror.createContext("/mirror/", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                ex.sendResponseHeaders(200, png.length);
                OutputStream os = ex.getResponseBody();
                os.write(png);
                os.close();
            }
        });
        mirror.start();
        int mirrorPort = mirror.getAddress().getPort();
        String savedYandex = FaviconResolver.yandexFaviconBase;
        String savedGoogle = FaviconResolver.googleFaviconBase;
        FaviconResolver.yandexFaviconBase = "http://127.0.0.1:" + mirrorPort + "/mirror/";
        FaviconResolver.googleFaviconBase = "http://127.0.0.1:" + mirrorPort + "/mirror-g/";

        try {
            // Server B: a site whose page declares nothing -> the mirror
            // service supplies the icon.
            HttpServer serverB = HttpServer.create(new java.net.InetSocketAddress(0), 0);
            serverB.setExecutor(daemonHttpExecutor());
            serverB.createContext("/favicon.ico", new HttpHandler() {
                @Override
                public void handle(HttpExchange ex) throws IOException {
                    ex.sendResponseHeaders(404, -1);
                    ex.close();
                }
            });
            serverB.createContext("/", new HttpHandler() {
                @Override
                public void handle(HttpExchange ex) throws IOException {
                    byte[] body = "<html><head><title>no icons here</title></head></html>"
                            .getBytes("UTF-8");
                    ex.sendResponseHeaders(200, body.length);
                    OutputStream os = ex.getResponseBody();
                    os.write(body);
                    os.close();
                }
            });
            serverB.start();
            int portB = serverB.getAddress().getPort();

            File dirB = tempDir("rnfavsvc");
            Feed seedB = new Feed("http://127.0.0.1:" + portB + "/feed.xml", "No icon site");
            seedB.siteURL = "http://127.0.0.1:" + portB + "/";
            FileOutputStream seedOutB = new FileOutputStream(new File(dirB, "feeds.json"));
            List<Object> seedArrB = new ArrayList<Object>();
            seedArrB.add(seedB.toJsonObject());
            seedOutB.write(MiniJson.write(seedArrB).getBytes("UTF-8"));
            seedOutB.close();

            final FeedStore storeB = new FeedStore(dirB);
            storeB.setNetworkTimeout(5);
            final Feed feedB = storeB.feeds().get(0);
            final CountDownLatch resolvedB = new CountDownLatch(1);
            storeB.addListener(new FeedStore.Listener() {
                @Override
                public void onFeedsChanged() {
                }

                @Override
                public void onFeedUpdated(Feed f) {
                    if (f.iconURL != null && f.iconURL.length() > 0) resolvedB.countDown();
                }

                @Override
                public void onItemChanged(FeedItem it) {
                }
            });
            storeB.maybeResolveFeedIcon(feedB);
            check(resolvedB.await(10, TimeUnit.SECONDS),
                    "favicon flow: empty site resolved through the mirror service");
            check(feedB.iconURL != null
                            && feedB.iconURL.startsWith("http://127.0.0.1:" + mirrorPort + "/mirror/"),
                    "favicon flow: mirror service icon saved");
            serverB.stop(0);

            // Server C: everything on the site answers 403 (the shape a
            // blocked client sees on klgd.ru) -> still resolved via mirror.
            HttpServer serverC = HttpServer.create(new java.net.InetSocketAddress(0), 0);
            serverC.setExecutor(daemonHttpExecutor());
            serverC.createContext("/", new HttpHandler() {
                @Override
                public void handle(HttpExchange ex) throws IOException {
                    ex.sendResponseHeaders(403, -1);
                    ex.close();
                }
            });
            serverC.start();
            int portC = serverC.getAddress().getPort();

            File dirC = tempDir("rnfavblocked");
            Feed seedC = new Feed("http://127.0.0.1:" + portC + "/rss/index.php?rss=y", "Blocked site");
            seedC.siteURL = "http://127.0.0.1:" + portC + "/";
            FileOutputStream seedOutC = new FileOutputStream(new File(dirC, "feeds.json"));
            List<Object> seedArrC = new ArrayList<Object>();
            seedArrC.add(seedC.toJsonObject());
            seedOutC.write(MiniJson.write(seedArrC).getBytes("UTF-8"));
            seedOutC.close();

            final FeedStore storeC = new FeedStore(dirC);
            storeC.setNetworkTimeout(5);
            final Feed feedC = storeC.feeds().get(0);
            final CountDownLatch resolvedC = new CountDownLatch(1);
            storeC.addListener(new FeedStore.Listener() {
                @Override
                public void onFeedsChanged() {
                }

                @Override
                public void onFeedUpdated(Feed f) {
                    if (f.iconURL != null && f.iconURL.length() > 0) resolvedC.countDown();
                }

                @Override
                public void onItemChanged(FeedItem it) {
                }
            });
            storeC.maybeResolveFeedIcon(feedC);
            check(resolvedC.await(10, TimeUnit.SECONDS),
                    "favicon flow: fully blocked site resolved through the mirror service");
            check(feedC.iconURL != null
                            && feedC.iconURL.startsWith("http://127.0.0.1:" + mirrorPort + "/mirror/"),
                    "favicon flow: blocked site got the mirror icon");
            serverC.stop(0);
        } finally {
            FaviconResolver.yandexFaviconBase = savedYandex;
            FaviconResolver.googleFaviconBase = savedGoogle;
        }

        serverA.stop(0);
        mirror.stop(0);
    }

    /** Daemon executor for the test HTTP servers so the JVM can exit. */
    private static java.util.concurrent.ExecutorService daemonHttpExecutor() {
        return java.util.concurrent.Executors.newFixedThreadPool(8,
                new java.util.concurrent.ThreadFactory() {
                    @Override
                    public Thread newThread(final Runnable r) {
                        Thread t = new Thread(new Runnable() {
                            @Override
                            public void run() {
                                r.run();
                            }
                        }, "rn-test-http");
                        t.setDaemon(true);
                        return t;
                    }
                });
    }

    /** Minimal PNG header whose IHDR declares the given dimensions. */
    static byte[] pngBytes(int w, int h) {
        byte[] b = new byte[32];
        b[0] = (byte) 0x89;
        b[1] = 0x50;
        b[2] = 0x4E;
        b[3] = 0x47;
        b[4] = 0x0D;
        b[5] = 0x0A;
        b[6] = 0x1A;
        b[7] = 0x0A;
        // IHDR chunk: length 13, type, then width/height big-endian.
        b[8] = 0;
        b[9] = 0;
        b[10] = 0;
        b[11] = 13;
        b[12] = 'I';
        b[13] = 'H';
        b[14] = 'D';
        b[15] = 'R';
        b[16] = (byte) (w >>> 24);
        b[17] = (byte) (w >>> 16);
        b[18] = (byte) (w >>> 8);
        b[19] = (byte) w;
        b[20] = (byte) (h >>> 24);
        b[21] = (byte) (h >>> 16);
        b[22] = (byte) (h >>> 8);
        b[23] = (byte) h;
        return b;
    }

    // ------------------------------------------------ icon quality selection

    /** Pixel measuring: every supported format parses to its real size. */
    private static void testImageScore() throws Exception {
        checkEq(180, FaviconResolver.imageScore(pngBytes(180, 180)), "score: PNG 180");
        checkEq(32, FaviconResolver.imageScore(pngBytes(32, 32)), "score: PNG 32");

        // GIF: "GIF89a" + little-endian 200x100
        byte[] gif = new byte[10];
        gif[0] = 'G';
        gif[1] = 'I';
        gif[2] = 'F';
        gif[3] = '8';
        gif[4] = '9';
        gif[5] = 'a';
        gif[6] = (byte) 200;
        gif[7] = 0;
        gif[8] = 100;
        gif[9] = 0;
        checkEq(200, FaviconResolver.imageScore(gif), "score: GIF 200x100");

        // JPEG: SOI + SOF0 with height 100, width 200 (big-endian)
        byte[] jpg = new byte[20];
        jpg[0] = (byte) 0xFF;
        jpg[1] = (byte) 0xD8;
        jpg[2] = (byte) 0xFF;
        jpg[3] = (byte) 0xC0;
        jpg[4] = 0;
        jpg[5] = 11; // segment length
        jpg[6] = 8;  // precision
        jpg[7] = 0;
        jpg[8] = 100; // height
        jpg[9] = 0;
        jpg[10] = (byte) 200; // width
        checkEq(200, FaviconResolver.imageScore(jpg), "score: JPEG 200x100");

        // ICO directory with a 16px and a 256px (0) frame -> 256, capped.
        byte[] ico = new byte[6 + 2 * 16];
        ico[2] = 1;  // type: icon
        ico[4] = 2;  // two frames
        ico[6 + 16] = 0; // second frame width 0 == 256
        checkEq(256, FaviconResolver.imageScore(ico), "score: ICO largest frame");

        // WEBP VP8X: RIFF....WEBPVP8X + 24-bit 199/99 (= 200x100)
        byte[] webp = new byte[30];
        byte[] riff = "RIFF".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] webp4 = "WEBP".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        byte[] vp8x = "VP8X".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        System.arraycopy(riff, 0, webp, 0, 4);
        System.arraycopy(webp4, 0, webp, 8, 4);
        System.arraycopy(vp8x, 0, webp, 12, 4);
        webp[24] = (byte) 199;
        webp[27] = (byte) 99;
        checkEq(200, FaviconResolver.imageScore(webp), "score: WEBP VP8X 200x100");

        checkEq(0, FaviconResolver.imageScore("<html>404</html>".getBytes("UTF-8")),
                "score: HTML page is 0");
        checkEq(0, FaviconResolver.imageScore(new byte[]{1, 2, 3, 4}), "score: garbage is 0");
    }

    /** Candidate collection: sizes attribute ordering, SVG skipping. */
    private static void testCollectCandidates() {
        String html = "<head>"
                + "<link rel=\"icon\" href=\"/tiny16.png\" sizes=\"16x16\">"
                + "<link rel=\"icon\" href=\"/big192.png\" sizes=\"192x192\">"
                + "<link rel=\"apple-touch-icon\" href=\"/touch.png\">"
                + "<link rel=\"icon\" type=\"image/svg+xml\" href=\"/vector.svg\">"
                + "</head>";
        java.util.List<FaviconResolver.Candidate> cs =
                FaviconResolver.collectCandidates(html, "https://s.com/");
        checkEq(3, cs.size(), "collect: SVG skipped, three candidates");
        check(cs.get(0).url.endsWith("/big192.png") && cs.get(0).declared == 192,
                "collect: largest declared first");
        check(cs.get(1).url.endsWith("/touch.png") && cs.get(1).declared == 180,
                "collect: apple-touch counted as 180");
        check(cs.get(2).url.endsWith("/tiny16.png") && cs.get(2).declared == 16,
                "collect: smallest declared last");

        // sizes="any" and multiple sizes in one attribute.
        String multi = "<head><link rel=\"icon\" href=\"/i.png\" sizes=\"32x32 512x512 any\"></head>";
        java.util.List<FaviconResolver.Candidate> m =
                FaviconResolver.collectCandidates(multi, "https://s.com/");
        checkEq(256, m.get(0).declared, "collect: max of sizes tokens, 'any' capped at 256");
    }

    /**
     * Quality selection end-to-end: a site declaring a 16px and a 180px icon
     * must end up with the 180px one, measured from real bytes - and a
     * previously saved large icon must survive a forced re-resolve against
     * smaller fresh candidates (the "never degrade" rule).
     */
    private static void testIconQualitySelection() throws Exception {
        final byte[] png16 = pngBytes(16, 16);
        final byte[] png180 = pngBytes(180, 180);
        final byte[] png256 = pngBytes(256, 256);

        HttpServer server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.setExecutor(daemonHttpExecutor());
        server.createContext("/tiny16.png", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                ex.sendResponseHeaders(200, png16.length);
                OutputStream os = ex.getResponseBody();
                os.write(png16);
                os.close();
            }
        });
        server.createContext("/big180.png", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                ex.sendResponseHeaders(200, png180.length);
                OutputStream os = ex.getResponseBody();
                os.write(png180);
                os.close();
            }
        });
        server.createContext("/huge256.png", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                ex.sendResponseHeaders(200, png256.length);
                OutputStream os = ex.getResponseBody();
                os.write(png256);
                os.close();
            }
        });
        server.createContext("/site1/", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] body = ("<head>"
                        + "<link rel=\"icon\" href=\"../tiny16.png\" sizes=\"16x16\">"
                        + "<link rel=\"icon\" href=\"../big180.png\" sizes=\"180x180\">"
                        + "</head>").getBytes("UTF-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        int port = server.getAddress().getPort();

        // Case 1: fresh feed -> the 180px icon wins over the 16px one.
        File dir = tempDir("rnqual1");
        writeSeedFeed(dir, "http://127.0.0.1:" + port + "/site1/feed.xml", "Q1", null);
        final FeedStore store = new FeedStore(dir);
        store.setNetworkTimeout(5);
        final Feed feed = store.feeds().get(0);
        final CountDownLatch done1 = new CountDownLatch(1);
        store.addListener(iconLatch(done1));
        store.maybeResolveFeedIcon(feed);
        check(done1.await(10, TimeUnit.SECONDS), "quality: fresh feed resolved");
        check(feed.iconURL != null && feed.iconURL.endsWith("/big180.png"),
                "quality: 180px icon beats the 16px one");

        // Case 2: saved 256px icon, page only declares a 16px one -> the
        // saved icon must survive a forced re-resolve.
        File dir2 = tempDir("rnqual2");
        writeSeedFeed(dir2, "http://127.0.0.1:" + port + "/site1/feed.xml", "Q2",
                "http://127.0.0.1:" + port + "/huge256.png");
        final FeedStore store2 = new FeedStore(dir2);
        store2.setNetworkTimeout(5);
        final Feed feed2 = store2.feeds().get(0);
        final CountDownLatch done2 = new CountDownLatch(1);
        // The latch fires on any icon update; for the "stays" case we simply
        // wait for the pass to finish by polling the tried set... simpler:
        // the store announces nothing when the icon stays, so wait a fixed
        // moment for the background task and then assert.
        store2.maybeResolveFeedIcon(feed2, true);
        Thread.sleep(1500); // the local server answers instantly
        check(feed2.iconURL != null && feed2.iconURL.endsWith("/huge256.png"),
                "quality: saved 256px icon survives the forced pass");

        // Case 3: saved 16px icon (the old "first working icon" bug), page
        // declares a 180px one -> the forced pass must upgrade it.
        File dir3 = tempDir("rnqual3");
        writeSeedFeed(dir3, "http://127.0.0.1:" + port + "/site1/feed.xml", "Q3",
                "http://127.0.0.1:" + port + "/tiny16.png");
        final FeedStore store3 = new FeedStore(dir3);
        store3.setNetworkTimeout(5);
        final Feed feed3 = store3.feeds().get(0);
        final CountDownLatch done3 = new CountDownLatch(1);
        store3.addListener(iconLatch(done3));
        store3.maybeResolveFeedIcon(feed3, true);
        check(done3.await(10, TimeUnit.SECONDS), "quality: upgrade pass ran");
        check(feed3.iconURL != null && feed3.iconURL.endsWith("/big180.png"),
                "quality: 16px saved icon upgraded to the 180px one");

        // The migration flag round-trips through settings.
        store3.markIconQualityPassDone();
        store3.flushPendingSaves();
        FeedStore reloaded = new FeedStore(dir3);
        check(!reloaded.needsIconQualityPass(), "quality: pass flag persisted");
        FeedStore fresh = new FeedStore(tempDir("rnqual4"));
        check(fresh.needsIconQualityPass(), "quality: fresh install needs the pass");

        server.stop(0);
    }

    /** Listener that counts down once any feed gains an icon. */
    private static FeedStore.Listener iconLatch(final CountDownLatch latch) {
        return new FeedStore.Listener() {
            @Override
            public void onFeedsChanged() {
            }

            @Override
            public void onFeedUpdated(Feed f) {
                if (f.iconURL != null && f.iconURL.length() > 0) latch.countDown();
            }

            @Override
            public void onItemChanged(FeedItem it) {
            }
        };
    }

    /** Write a one-feed feeds.json seed with an optional saved icon URL. */
    private static void writeSeedFeed(File dir, String url, String title, String iconUrl) throws IOException {
        Feed f = new Feed(url, title);
        if (iconUrl != null) f.iconURL = iconUrl;
        FileOutputStream out = new FileOutputStream(new File(dir, "feeds.json"));
        List<Object> arr = new ArrayList<Object>();
        arr.add(f.toJsonObject());
        out.write(MiniJson.write(arr).getBytes("UTF-8"));
        out.close();
    }

    // ------------------------------------------------------ target=_blank fix

    private static void testStripTargetBlank() {
        String html = "<p><a href=\"https://habr.com/x\" target=\"_blank\">Читать далее</a></p>";
        String out = HtmlUtil.stripTargetBlank(html);
        check(out.contains("href=\"https://habr.com/x\"") && !out.toLowerCase().contains("target"),
                "stripTargetBlank: double-quoted target removed, href intact");

        String single = "<a target='_blank' href='https://y.com/'>A</a>";
        String out2 = HtmlUtil.stripTargetBlank(single);
        check(out2.contains("href='https://y.com/'") && !out2.toLowerCase().contains("target"),
                "stripTargetBlank: single-quoted target removed");

        String none = "<a href='https://z.com/'>B</a>";
        check(none == HtmlUtil.stripTargetBlank(none), "stripTargetBlank: untouched passthrough");
    }

    // --------------------------------------------------------- pinned feed

    /**
     * The release-notes feed is permanent for every install: created when
     * missing (new and old users alike), never deletable, but reorderable.
     */
    private static void testPinnedFeed() throws Exception {
        FeedStore.pinnedEnsureEnabled = true;
        try {
            File dir = tempDir("rnpinned");
            FeedStore store = new FeedStore(dir); // fresh install
            checkEq(7, store.feedCount(), "pinned: 6 defaults + the release feed");
            Feed pinned = store.feeds().get(6);
            check(pinned.url.equals(FeedStore.PINNED_FEED_URL) && pinned.pinned,
                    "pinned: release feed present and flagged");

            // Deletion is refused.
            store.removeFeed(pinned);
            checkEq(7, store.feedCount(), "pinned: delete ignored");

            // Reordering works.
            store.moveFeed(6, 0);
            check(store.feeds().get(0).url.equals(FeedStore.PINNED_FEED_URL),
                    "pinned: moved to the top");

            // Persists; no duplicate appears on reload.
            store.flushPendingSaves();
            FeedStore reloaded = new FeedStore(dir);
            int seen = 0;
            for (Feed f : reloaded.feeds()) {
                if (f.url.equals(FeedStore.PINNED_FEED_URL)) {
                    seen++;
                    check(f.pinned, "pinned: flag survives reload");
                }
            }
            checkEq(1, seen, "pinned: exactly one release feed after reload");
            check(reloaded.feeds().get(0).url.equals(FeedStore.PINNED_FEED_URL),
                    "pinned: position survives reload");

            // addFeed of the same URL returns the existing pinned feed.
            final CountDownLatch dup = new CountDownLatch(1);
            final List<Feed> got = new ArrayList<Feed>();
            reloaded.addFeed(FeedStore.PINNED_FEED_URL, "Other title", null,
                    new FeedStore.Callback<FeedStore.AddResult>() {
                        @Override
                        public void onResult(FeedStore.AddResult r) {
                            if (r.feed != null) got.add(r.feed);
                            dup.countDown();
                        }
                    });
            dup.await(10, TimeUnit.SECONDS);
            check(got.size() == 1 && got.get(0).pinned, "pinned: duplicate add returns the pinned feed");
        } finally {
            FeedStore.pinnedEnsureEnabled = false;
        }
    }

    // ------------------------------------------------------------- new count

    /** applyParsedFeed counts genuinely new items for "Обновлено: … Новых: N". */
    private static void testNewCountOnRefresh() throws Exception {
        HttpServer server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.setExecutor(daemonHttpExecutor());
        final String xml = "<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>NewCount feed</title>"
                + "<item><title>one</title><guid>g1</guid><description>a</description></item>"
                + "<item><title>two</title><guid>g2</guid><description>b</description></item>"
                + "</channel></rss>";
        server.createContext("/feed.xml", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] body = xml.getBytes("UTF-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        int port = server.getAddress().getPort();

        File dir = tempDir("rnnewcount");
        Feed seedFeed = new Feed("http://127.0.0.1:" + port + "/feed.xml", "NewCount feed");
        FeedItem existing = new FeedItem();
        existing.identifier = "g1";
        existing.title = "one";
        existing.isRead = true;
        existing.publishDate = System.currentTimeMillis();
        seedFeed.items.add(existing);
        FileOutputStream out = new FileOutputStream(new File(dir, "feeds.json"));
        List<Object> arr = new ArrayList<Object>();
        arr.add(seedFeed.toJsonObject());
        out.write(MiniJson.write(arr).getBytes("UTF-8"));
        out.close();

        FeedStore store = new FeedStore(dir);
        store.setNetworkTimeout(5);
        Feed feed = store.feeds().get(0);
        checkEq(1, feed.items.size(), "newCount: one existing item seeded");

        final CountDownLatch done = new CountDownLatch(1);
        store.refreshFeed(feed, false, new FeedStore.Callback<Boolean>() {
            @Override
            public void onResult(Boolean ok) {
                done.countDown();
            }
        });
        check(done.await(10, TimeUnit.SECONDS), "newCount: refresh completed");

        checkEq(2, feed.items.size(), "newCount: both items after refresh");
        checkEq(1, feed.newCount, "newCount: exactly one genuinely new item");
        check(feed.lastUpdated > 0, "newCount: lastUpdated set");

        // A second identical refresh finds nothing new.
        final CountDownLatch done2 = new CountDownLatch(1);
        store.refreshFeed(feed, false, new FeedStore.Callback<Boolean>() {
            @Override
            public void onResult(Boolean ok) {
                done2.countDown();
            }
        });
        done2.await(10, TimeUnit.SECONDS);
        checkEq(0, feed.newCount, "newCount: second refresh reports zero new");

        // newCount survives persistence.
        store.flushPendingSaves();
        FeedStore reloaded = new FeedStore(dir);
        checkEq(0, reloaded.feeds().get(0).newCount, "newCount: persisted");

        server.stop(0);
    }

    // ---------------------------------------------------- retention at refresh

    /**
     * The retention purge must run BEFORE the feed is announced, so the
     * unread badge shows its final value right away (task: the count used
     * to shrink visibly a moment after the refresh).
     */
    private static void testPurgeDuringRefresh() throws Exception {
        HttpServer server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.setExecutor(daemonHttpExecutor());
        final String xml = "<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>Purge feed</title>"
                + "<item><title>old</title><guid>g1</guid><description>a</description>"
                + "<pubDate>Thu, 01 Jan 2026 00:00:00 +0000</pubDate></item>"
                + "</channel></rss>";
        server.createContext("/feed.xml", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] body = xml.getBytes("UTF-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        int port = server.getAddress().getPort();

        File dir = tempDir("rnpurge");
        writeSeedFeed(dir, "http://127.0.0.1:" + port + "/feed.xml", "Purge feed", null);
        final FeedStore store = new FeedStore(dir);
        store.setNetworkTimeout(5);
        store.setRetentionDays(30);
        final Feed feed = store.feeds().get(0);

        final CountDownLatch done = new CountDownLatch(1);
        final List<Integer> announcedCount = new ArrayList<Integer>();
        store.addListener(new FeedStore.Listener() {
            @Override
            public void onFeedsChanged() {
            }

            @Override
            public void onFeedUpdated(Feed f) {
                announcedCount.add(f.items.size());
                done.countDown();
            }

            @Override
            public void onItemChanged(FeedItem it) {
            }
        });
        store.refreshFeed(feed, false, new FeedStore.Callback<Boolean>() {
            @Override
            public void onResult(Boolean ok) {
                done.countDown();
            }
        });
        check(done.await(10, TimeUnit.SECONDS), "purge: refresh completed");

        // The single item is a year old: the announcement and the final
        // state must both show zero items (filtered, never shrinking after).
        checkEq(0, feed.items.size(), "purge: old item removed at refresh");
        check(!announcedCount.isEmpty() && announcedCount.get(0) == 0,
                "purge: announcement already carried the filtered count");

        server.stop(0);
    }

    // ---------------------------------------- retention re-listing ("5438")

    /**
     * The reported "Новых" must be the growth of the UNREAD count, not the
     * count of items the feed lists that the store no longer remembers.
     * A feed that re-lists old (retention-purged) items reports zero new -
     * the real-world case where "New: 5438" appeared on a fully read feed.
     */
    private static void testNewCountIgnoresRetentionRelist() throws Exception {
        HttpServer server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        server.setExecutor(daemonHttpExecutor());
        final String xml = "<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>Relist feed</title>"
                + "<item><title>ancient</title><guid>g1</guid><description>a</description>"
                + "<pubDate>Thu, 01 Jan 2026 00:00:00 +0000</pubDate></item>"
                + "</channel></rss>";
        server.createContext("/feed.xml", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] body = xml.getBytes("UTF-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        server.start();
        int port = server.getAddress().getPort();

        // A feed whose stored copy was already retention-purged (no items).
        File dir = tempDir("rnrelist");
        writeSeedFeed(dir, "http://127.0.0.1:" + port + "/feed.xml", "Relist feed", null);
        FeedStore store = new FeedStore(dir);
        store.setNetworkTimeout(5);
        store.setRetentionDays(30);
        Feed feed = store.feeds().get(0);

        final CountDownLatch done = new CountDownLatch(1);
        store.refreshFeed(feed, false, new FeedStore.Callback<Boolean>() {
            @Override
            public void onResult(Boolean ok) {
                done.countDown();
            }
        });
        check(done.await(10, TimeUnit.SECONDS), "relist: refresh completed");

        // The feed re-listed an ancient item; retention filtered it back
        // out, the unread count never grew, so nothing is "new".
        checkEq(0, feed.items.size(), "relist: ancient item filtered");
        checkEq(0, feed.newCount, "relist: nothing reported as new (was the 5438 bug)");

        // Now a genuinely new item arrives -> exactly one new.
        final String xml2 = "<?xml version=\"1.0\"?><rss version=\"2.0\"><channel><title>Relist feed</title>"
                + "<item><title>fresh</title><guid>g2</guid><description>b</description>"
                + "<pubDate>" + rfc8601Now() + "</pubDate></item>"
                + "</channel></rss>";
        server.removeContext("/feed.xml");
        server.createContext("/feed.xml", new HttpHandler() {
            @Override
            public void handle(HttpExchange ex) throws IOException {
                byte[] body = xml2.getBytes("UTF-8");
                ex.sendResponseHeaders(200, body.length);
                OutputStream os = ex.getResponseBody();
                os.write(body);
                os.close();
            }
        });
        final CountDownLatch done2 = new CountDownLatch(1);
        store.refreshFeed(feed, false, new FeedStore.Callback<Boolean>() {
            @Override
            public void onResult(Boolean ok) {
                done2.countDown();
            }
        });
        done2.await(10, TimeUnit.SECONDS);
        checkEq(1, feed.unreadCount(), "relist: one unread after the fresh item");
        checkEq(1, feed.newCount, "relist: exactly one reported as new");

        server.stop(0);
    }

    /** RFC 822 "now" for freshly published test items. */
    private static String rfc8601Now() {
        String d = new java.text.SimpleDateFormat(
                "EEE, dd MMM yyyy HH:mm:ss Z", java.util.Locale.US)
                .format(new java.util.Date());
        return d;
    }

    // ------------------------------------------------------- export / import

    private static void testFeedExportImport() throws Exception {
        File dir = tempDir("rnexport");
        StringBuilder json = new StringBuilder("[");
        String[][] seeds = {
                {"https://a.example/rss", "Feed A", "News"},
                {"https://b.example/rss", "Feed B", "Tech"},
        };
        for (int i = 0; i < seeds.length; i++) {
            if (i > 0) json.append(",");
            Feed f = new Feed(seeds[i][0], seeds[i][1]);
            f.category = seeds[i][2];
            json.append(MiniJson.write(f.toJsonObject()));
        }
        json.append("]");
        FileOutputStream out = new FileOutputStream(new File(dir, "feeds.json"));
        out.write(json.toString().getBytes("UTF-8"));
        out.close();

        FeedStore store = new FeedStore(dir);

        // Export: JSON with url/title/category for every feed.
        String exported = store.exportFeeds();
        Object parsed = MiniJson.parse(exported);
        check(parsed instanceof List && ((List<?>) parsed).size() == 2, "export: two feeds as JSON");
        @SuppressWarnings("unchecked")
        Map<String, Object> first = (Map<String, Object>) ((List<Object>) parsed).get(0);
        checkEq("https://a.example/rss", MiniJson.str(first, "url"), "export: url field");
        checkEq("Feed A", MiniJson.str(first, "title"), "export: title field");
        checkEq("News", MiniJson.str(first, "category"), "export: category field");

        // Import the same export: everything already exists.
        FeedStore.ImportResult same = store.importFeeds(exported);
        checkEq(0, same.added, "import: duplicates not re-added");
        checkEq(2, same.skipped, "import: both existing feeds skipped");

        // Import JSON with one new + one duplicate.
        String newJson = "[{\"url\":\"https://c.example/rss\",\"title\":\"Feed C\",\"category\":\"News\"},"
                + "{\"url\":\"https://a.example/rss\",\"title\":\"Feed A\",\"category\":\"News\"}]";
        FeedStore.ImportResult mixed = store.importFeeds(newJson);
        checkEq(1, mixed.added, "import: one new feed added");
        checkEq(1, mixed.skipped, "import: one duplicate skipped");
        checkEq(3, store.feedCount(), "import: store now has three feeds");
        checkEq("Feed C", store.feeds().get(2).title, "import: new feed keeps its title");

        // Plain-text import: one URL per line, mixed with junk.
        FeedStore.ImportResult text = store.importFeeds(
                "https://d.example/rss\nhttps://a.example/rss\n# a comment line\n\nhttps://e.example/feed");
        checkEq(2, text.added, "import plain text: two new URLs added");
        checkEq(1, text.skipped, "import plain text: duplicate skipped");
        checkEq(5, store.feedCount(), "import plain text: five feeds total");
        checkEq("https://d.example/rss", store.feeds().get(3).url, "import plain text: URL kept as title placeholder");

        // Import survives a store reload (persisted).
        store.flushPendingSaves();
        FeedStore reloaded = new FeedStore(dir);
        checkEq(5, reloaded.feedCount(), "import: persisted after reload");

        // Garbage import: nothing added, no crash; junk lines are reported invalid.
        FeedStore.ImportResult garbage = store.importFeeds("hello world\nnot-a-url");
        checkEq(0, garbage.added, "import garbage: nothing added");
        checkEq(2, garbage.invalid, "import garbage: junk lines counted invalid");
        checkEq(5, store.feedCount(), "import garbage: store unchanged");
    }

    // ---------------------------------------------------- parallel refresh

    /**
     * The refresh must announce each feed as it completes (in any order) -
     * that is what makes the feed list update dynamically - and must fire
     * the completion exactly once at the end.
     */
    private static void testParallelRefreshNotifiesPerFeed() throws Exception {
        // One endpoint per feed with different, overlapping delays so the
        // completion order differs from the request order.
        HttpServer server = HttpServer.create(new java.net.InetSocketAddress(0), 0);
        // Without an executor the built-in server serves requests one at a
        // time, which would serialize the delays and defeat the test.
        // Daemon threads so the JVM can exit when main() is done.
        server.setExecutor(java.util.concurrent.Executors.newFixedThreadPool(8,
                new java.util.concurrent.ThreadFactory() {
                    @Override
                    public Thread newThread(final Runnable r) {
                        Thread t = new Thread(new Runnable() {
                            @Override
                            public void run() {
                                r.run();
                            }
                        }, "rn-test-http");
                        t.setDaemon(true);
                        return t;
                    }
                }));
        int[] delays = {400, 50, 250, 120};
        for (int i = 0; i < delays.length; i++) {
            final int delay = delays[i];
            server.createContext("/feed" + i + ".xml", new HttpHandler() {
                @Override
                public void handle(HttpExchange ex) throws IOException {
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException ignore) {
                    }
                    byte[] body = ("<?xml version=\"1.0\"?><rss version=\"2.0\"><channel>"
                            + "<title>Feed " + delay + "</title>"
                            + "<item><title>i" + delay + "</title><description>d</description></item>"
                            + "</channel></rss>").getBytes("UTF-8");
                    ex.sendResponseHeaders(200, body.length);
                    OutputStream os = ex.getResponseBody();
                    os.write(body);
                    os.close();
                }
            });
        }
        server.start();
        int port = server.getAddress().getPort();

        File dir = tempDir("rnparallel");
        StringBuilder json = new StringBuilder("[");
        for (int i = 0; i < delays.length; i++) {
            if (i > 0) json.append(",");
            // Empty title: the refresh is then allowed to replace it with the
            // parsed one ("Feed <delay>"), which is how the test tells feeds apart.
            json.append(MiniJson.write(new Feed(
                    "http://127.0.0.1:" + port + "/feed" + i + ".xml", "").toJsonObject()));
        }
        json.append("]");
        FileOutputStream out = new FileOutputStream(new File(dir, "feeds.json"));
        out.write(json.toString().getBytes("UTF-8"));
        out.close();

        final FeedStore store = new FeedStore(dir);
        store.setNetworkTimeout(5);

        final List<String> updatedInOrder = java.util.Collections.synchronizedList(new ArrayList<String>());
        final AtomicInteger completionCalls = new AtomicInteger();
        final CountDownLatch done = new CountDownLatch(1);

        store.addListener(new FeedStore.Listener() {
            @Override
            public void onFeedsChanged() {
            }

            @Override
            public void onFeedUpdated(Feed f) {
                // Last error null => this feed finished successfully.
                if (f.lastError == null) updatedInOrder.add(f.title);
            }

            @Override
            public void onItemChanged(FeedItem it) {
            }
        });

        store.refreshAll(new FeedStore.Callback<Boolean>() {
            @Override
            public void onResult(Boolean ok) {
                completionCalls.incrementAndGet();
                done.countDown();
            }
        });

        check(done.await(15, TimeUnit.SECONDS), "parallel refresh completes");
        checkEq(4, updatedInOrder.size(), "parallel refresh: each feed announced");
        checkEq(1, completionCalls.get(), "parallel refresh: completion fired once");

        // Fast feeds finish before slow ones: dynamic order, not request order.
        check(updatedInOrder.indexOf("Feed 50") < updatedInOrder.indexOf("Feed 400"),
                "parallel refresh: faster feed announced earlier");
        server.stop(0);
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
