package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.Client;
import dev.danielstephenson.arbor.api.ItemHandle;
import dev.danielstephenson.arbor.api.ItemSpec;
import dev.danielstephenson.arbor.api.ModContext;
import dev.danielstephenson.arbor.api.ModInfo;
import dev.danielstephenson.arbor.api.ModLogger;
import dev.danielstephenson.arbor.api.RecipeSpec;
import dev.danielstephenson.arbor.api.Side;
import dev.danielstephenson.arbor.api.Ui;
import dev.danielstephenson.arbor.api.UiLimits;
import dev.danielstephenson.arbor.api.UiScreen;
import dev.danielstephenson.arbor.bridge.ArborBridge;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;

/**
 * Offline proof of the loader's robustness: mod metadata, dependency order, rejected mods, isolation of
 * failing mods and services between mods. Uses the real test mod jars from the build (tests/mods/*) and
 * small jars generated here from test/mod-template (compiled with the JDK compiler, nothing committed).
 * Usage: ModRobustnessTest &lt;build/test-mods&gt; &lt;mod template file&gt; &lt;work dir&gt;
 */
public final class ModRobustnessTest {
    private static Path template;
    private static Path work;

    public static void main(String[] args) throws Exception {
        Path testMods = Path.of(args[0]);
        template = Path.of(args[1]);
        work = Path.of(args[2]);
        deleteTree(work);
        Files.createDirectories(work);
        versions();
        uiTree();
        minimapCore();
        bridgeJarCheck();
        descriptors();
        resolver();
        services();
        data();
        uiWire();
        food();
        recipes();
        json();
        dataMods();
        permissions();
        richText();
        realJars(testMods);
        generatedJars();
        System.out.println("ModRobustnessTest: PASS");
    }

    // ---- the declarative UI tree (U1a) ----

    // ---- the minimap core: HudCanvas.image budgets, feature policies ----

    private static void minimapCore() {
        int[] px = new int[16 * 16];
        HudTextures.validate(0, px, 16, 16, 1);
        HudTextures.validate(3, new int[256 * 256], 256, 256, 8);
        check("image: null pixels", rejects(() -> HudTextures.validate(0, null, 16, 16, 1)));
        check("image: zero width", rejects(() -> HudTextures.validate(0, px, 0, 16, 1)));
        check("image: negative height", rejects(() -> HudTextures.validate(0, px, 16, -1, 1)));
        check("image: over the 256 cap", rejects(() -> HudTextures.validate(0, new int[257 * 16], 257, 16, 1)));
        check("image: short array", rejects(() -> HudTextures.validate(0, new int[10], 16, 16, 1)));
        check("image: scale 0", rejects(() -> HudTextures.validate(0, px, 16, 16, 0)));
        check("image: scale over the cap", rejects(() -> HudTextures.validate(0, px, 16, 16, 9)));
        check("image: slot over the budget", rejects(() -> HudTextures.validate(4, px, 16, 16, 1)));
        check("image: negative slot", rejects(() -> HudTextures.validate(-1, px, 16, 16, 1)));
        int[] other = px.clone();
        check("image: no upload when unchanged", !HudTextures.needsUpload(px.clone(), 16, 16, other, 16, 16));
        other[5] = 0xFF00FF00;
        check("image: upload when a pixel changed", HudTextures.needsUpload(px, 16, 16, other, 16, 16));
        check("image: upload when the size changed", HudTextures.needsUpload(px, 16, 16, new int[64], 8, 8));
        check("image: upload when new", HudTextures.needsUpload(null, 0, 0, px, 16, 16));
        check("image: budget is 4 slots of at most 256x256",
                dev.danielstephenson.arbor.api.HudCanvas.MAX_IMAGE_SLOTS == 4 && dev.danielstephenson.arbor.api.HudCanvas.MAX_IMAGE_SIDE == 256);

        check("policy: key ok", FeaturePolicies.validToken("minimap") && FeaturePolicies.validToken("a.b-c_1"));
        check("policy: null/empty/upper/space/comma/equals rejected",
                !FeaturePolicies.validToken(null) && !FeaturePolicies.validToken("") && !FeaturePolicies.validToken("Mini")
                        && !FeaturePolicies.validToken("a b") && !FeaturePolicies.validToken("a,b") && !FeaturePolicies.validToken("a=b"));
        check("policy: 25 characters rejected", !FeaturePolicies.validToken("a".repeat(25)) && FeaturePolicies.validToken("a".repeat(24)));
        FeaturePolicies fp = new FeaturePolicies();
        fp.set("minimap", "off");
        fp.set("radar", "surface");
        check("policy: bad value rejected", rejects(() -> fp.set("minimap", "x,y")));
        check("policy: bad key rejected", rejects(() -> fp.set("Bad", "off")));
        String caps = FeaturePolicies.encode(1, fp.snapshot());
        check("policy: encode keeps ui= first", caps.equals("ui=1,p.minimap=off,p.radar=surface"));
        check("policy: parse round trip", FeaturePolicies.parse(caps).equals(fp.snapshot()));
        check("policy: old peers still read ui=", UiWire.parseUiVersion(caps) == 1);
        check("policy: parse skips junk", FeaturePolicies.parse("ui=1,p.=x,p.a=B C,p.ok=on,zz,p.n").equals(Map.of("ok", "on")));
        check("policy: parse of null/oversized gives none",
                FeaturePolicies.parse(null).isEmpty() && FeaturePolicies.parse("p.a=b,".repeat(300)).isEmpty());
        FeaturePolicies many = new FeaturePolicies();
        for (int i = 0; i < FeaturePolicies.MAX_POLICIES; i++) {
            many.set("k" + i, "v");
        }
        check("policy: at most 16", rejects(() -> many.set("extra", "v")));
        many.set("k0", "w");
        many.clear("k1");
        many.set("extra", "v");
        check("policy: replace and clear keep the budget", many.snapshot().size() == FeaturePolicies.MAX_POLICIES);
        check("policy: a full encode fits in a caps message",
                FeaturePolicies.encode(1, many.snapshot()).length() <= FeaturePolicies.MAX_CAPS_BYTES);
        FeaturePolicies big = new FeaturePolicies();
        for (int i = 0; i < FeaturePolicies.MAX_POLICIES; i++) {
            big.set(("k" + "x".repeat(22) + i).substring(0, 24 - String.valueOf(i).length()) + i, "v".repeat(24));
        }
        String fullPolicies = FeaturePolicies.encodePolicies(big.snapshot());
        String capsMsg = FeaturePolicies.encodeCaps(1);
        check("policy: 16 max-length policies are over 256 bytes", fullPolicies.length() > 256
                && fullPolicies.length() <= FeaturePolicies.MAX_CAPS_BYTES
                && FeaturePolicies.parse(fullPolicies).equals(big.snapshot()));
        check("policy: the caps message stays small and starts with ui=N", capsMsg.equals("ui=1") && capsMsg.length() <= 256);
        check("policy: an old peer (256 limit) still reads ui=N", oldParseUi(capsMsg) == 1);
        check("policy: the old single-message form would have been lost", oldParseUi(FeaturePolicies.encode(1, big.snapshot())) == 0);
        check("policy: texture names of 'A b' and 'a_b' differ",
                !HudTextures.textureName("A b", 0).equals(HudTextures.textureName("a_b", 0)));
        System.out.println("ModRobustnessTest: minimap core ok");
    }

    /** The 0.6.x reading of a caps message: over 256 characters is empty. */
    private static int oldParseUi(String caps) {
        if (caps.length() > 256) {
            return 0;
        }
        for (String part : caps.split(",")) {
            if (part.startsWith("ui=")) {
                return Integer.parseInt(part.substring(3));
            }
        }
        return 0;
    }

    private static void check(String what, boolean ok) {
        if (!ok) {
            throw new AssertionError("FAIL: " + what);
        }
    }

    private static boolean rejects(Runnable r) {
        try {
            r.run();
            return false;
        } catch (IllegalArgumentException e) {
            return true;
        }
    }

    private static void uiTree() throws Exception {
        var ok = UiScreen.builder("t").root(Ui.column(Ui.label("a"), Ui.row(Ui.button("go", "Go"), Ui.textField("name", "h", "x")))).build();
        check(UiScreen.validate(ok.root()).size() == 2, "ids of a valid tree are collected");
        check(UiScreen.validate(ok.root()).get("go") == dev.danielstephenson.arbor.api.Node.Kind.BUTTON, "id maps to its kind");
        check(ok.clickHandler("go") == null && ok.changeHandler("name") == null, "no handler registered yet");
        var withHandlers = UiScreen.builder("t").root(ok.root()).onClick("go", (c, s) -> { }).onChange("name", (c, s) -> { }).build();
        check(withHandlers.clickHandler("go") != null && withHandlers.changeHandler("name") != null, "handlers are kept");
        check(rejects(() -> UiScreen.validate(Ui.column(Ui.button("a", "x"), Ui.button("a", "y")))), "duplicate ids are rejected");
        check(rejects(() -> UiScreen.validate(Ui.button("Bad Id", "x"))), "bad id characters are rejected");
        check(rejects(() -> UiScreen.validate(Ui.button("x".repeat(UiLimits.MAX_ID + 1), "x"))), "over-long ids are rejected");
        check(rejects(() -> UiScreen.builder("t").root(ok.root()).onClick("name", (c, s) -> { }).build()), "onClick on a text field is rejected");
        check(rejects(() -> UiScreen.builder("t").root(ok.root()).onChange("go", (c, s) -> { }).build()), "onChange on a button is rejected");
        check(rejects(() -> UiScreen.builder("t").root(ok.root()).onClick("missing", (c, s) -> { }).build()), "handler for an unknown id is rejected");
        var deep = Ui.label("leaf");
        for (int i = 0; i < UiLimits.MAX_DEPTH - 1; i++) {
            deep = Ui.column(deep);
        }
        var deepNode = deep;
        UiScreen.validate(deepNode);
        check(rejects(() -> UiScreen.validate(Ui.column(deepNode))), "depth beyond the limit is rejected");
        var many = new dev.danielstephenson.arbor.api.Node[UiLimits.MAX_NODES];
        for (int i = 0; i < many.length; i++) {
            many[i] = Ui.label("l");
        }
        check(rejects(() -> UiScreen.validate(Ui.column(many))), "node count beyond the limit is rejected");
        check(rejects(() -> Ui.grid(UiLimits.MAX_GRID_COLUMNS + 1, Ui.label("a"))), "too many grid columns are rejected");
        check(rejects(() -> UiScreen.validate(Ui.label("x".repeat(UiLimits.MAX_TEXT + 1)))), "over-long text is rejected");
        check(rejects(() -> UiScreen.validate(Ui.textField("f", "h", "x".repeat(UiLimits.MAX_FIELD_VALUE + 1)))), "over-long field value is rejected");
        check(rejects(() -> Ui.label("a").width(5000)), "out-of-range width is rejected");
        check(Ui.label("a").width(80).width() == 80, "width() returns a sized copy");
        Client old = new Client() {
            public long tickCount() { return 0; }
            public Object handle() { return null; }
            public void showMessage(String text) { }
            public void showActionBar(String text) { }
            public void openScreen(dev.danielstephenson.arbor.api.ModScreen screen) { }
            public void openModsScreen() { }
            public void closeScreen() { }
        };
        boolean threw = false;
        try {
            old.openScreen(ok);
        } catch (UnsupportedOperationException e) {
            threw = e.getMessage().contains("needs Arbor 0.7.0 or later");
        }
        check(threw, "Client.openScreen default throws a clear UnsupportedOperationException");
        dev.danielstephenson.arbor.api.ClientEvents oldEvents = new dev.danielstephenson.arbor.api.ClientEvents() {
            public void onClientStarted(java.util.function.Consumer<Client> l) { }
            public void onTitleScreen(java.util.function.Consumer<Client> l) { }
            public void onClientTick(java.util.function.Consumer<Client> l) { }
            public void onClientStopping(java.util.function.Consumer<Client> l) { }
            public void onHudText(java.util.function.Consumer<dev.danielstephenson.arbor.api.HudCanvas> l) { }
            public void onJoinWorld(java.util.function.Consumer<Client> l) { }
            public void onLeaveWorld(java.util.function.Consumer<Client> l) { }
            public void registerConfigScreen(java.util.function.Supplier<dev.danielstephenson.arbor.api.ModScreen> s) { }
            public dev.danielstephenson.arbor.api.KeyBinding registerKey(String a, String b, String c, String d, java.util.function.Consumer<Client> e) { return null; }
            public dev.danielstephenson.arbor.api.KeyBinding registerKey(String a, String b, int c, String d, java.util.function.Consumer<Client> e) { return null; }
        };
        boolean screenThrew = false;
        try {
            oldEvents.onScreenBuilt(dev.danielstephenson.arbor.api.ScreenKind.TITLE, c -> { });
        } catch (UnsupportedOperationException e) {
            screenThrew = e.getMessage().contains("needs Arbor 0.7.0 or later");
        }
        check(screenThrew, "ClientEvents.onScreenBuilt default throws a clear UnsupportedOperationException");
        uiWidgets();
    }

    private static void uiWidgets() throws Exception {
        var w = Ui.column(Ui.slider("qty", "Qty", 0, 10, 1, 3), Ui.toggle("flag", "F", true),
                Ui.cycle("mode", "M", java.util.List.of("a", "b"), 1),
                Ui.list("rows", java.util.List.of(new dev.danielstephenson.arbor.api.ListItem("r1", "One")), -1),
                Ui.tabs("tabs", new dev.danielstephenson.arbor.api.Tab("t1", "T1", Ui.label("x")),
                        new dev.danielstephenson.arbor.api.Tab("t2", "T2", Ui.itemIcon("minecraft:diamond", 2))));
        var ids = UiScreen.validate(w);
        check(ids.get("qty") == dev.danielstephenson.arbor.api.Node.Kind.SLIDER && ids.size() == 5, "widget ids (slider, toggle, cycle, list, tabs) are collected: " + ids.keySet());
        check(rejects(() -> Ui.slider("s", "S", 5, 5, 1, 5)), "slider with min >= max is rejected");
        check(rejects(() -> Ui.slider("s", "S", 0, 10, 0, 5)), "slider with step 0 is rejected");
        check(rejects(() -> Ui.slider("s", "S", 0, 10, 20, 5)), "slider with step > range is rejected");
        check(rejects(() -> Ui.slider("s", "S", 0, 10, 1, 11)), "slider initial outside the range is rejected");
        check(rejects(() -> Ui.slider("s", "S", 0, Double.NaN, 1, 1)), "slider with NaN is rejected");
        check(rejects(() -> Ui.cycle("c", "C", java.util.List.of(), 0)), "cycle without options is rejected");
        check(rejects(() -> Ui.cycle("c", "C", java.util.List.of("a"), 1)), "cycle initial index out of range is rejected");
        check(rejects(() -> Ui.list("l", java.util.List.of(new dev.danielstephenson.arbor.api.ListItem("a", "x")), 1)),
                "list selection out of range is rejected");
        check(rejects(() -> UiScreen.validate(Ui.column(Ui.button("t1", "x"), Ui.tabs("tb",
                new dev.danielstephenson.arbor.api.Tab("t1", "T", Ui.label("x")))))), "tab key clashing with an id is rejected");
        check(rejects(() -> UiScreen.validate(Ui.list("l", java.util.List.of(new dev.danielstephenson.arbor.api.ListItem("a", "x"),
                new dev.danielstephenson.arbor.api.ListItem("a", "y")), -1))), "duplicate row keys are rejected");
        check(rejects(() -> Ui.tabs("t")), "tabs without a tab is rejected");
        check(rejects(() -> Ui.itemIcon("Not An Id", 1)), "item icon with a bad item id is rejected");
        check(rejects(() -> Ui.itemIcon("minecraft:stone", UiLimits.MAX_ICON_COUNT + 1)), "item icon count over the limit is rejected");
        check(rejects(() -> Ui.itemIcon("minecraft:stone", 0)), "item icon count 0 is rejected");
        check(UiScreen.builder("t").root(w).onChange("qty", (c, s) -> { }).onChange("tabs", (c, s) -> { }).build() != null,
                "onChange accepts slider and tabs");
        check(rejects(() -> UiScreen.builder("t").root(w).onClick("qty", (c, s) -> { }).build()), "onClick on a slider is rejected");
        var n = Ui.slider("s", "S", 0, 1, 0.25, 0);
        check(UiScreens.snap(n, 0.3) == 0.25 && UiScreens.snap(n, 5) == 1.0 && UiScreens.snap(n, -3) == 0.0, "slider values snap and clamp");
        check(UiScreens.snap(Ui.slider("s", "S", 0, 10, 3, 0), 10) == 9.0, "a last partial step stays inside the range");
        check(UiScreens.formatNumber(7).equals("7") && UiScreens.formatNumber(2.5).equals("2.5"), "slider values print without a trailing .0");
        var state = new dev.danielstephenson.arbor.api.UiState() {
            public String text(String id) { return ""; }
            public void set(String id, String value) { }
            public java.util.Map<String, String> snapshot() { return java.util.Map.of(); }
        };
        boolean[] threw = {false, false, false};
        try { state.flag("a"); } catch (UnsupportedOperationException e) { threw[0] = e.getMessage().contains("needs Arbor 0.7.0 or later"); }
        try { state.index("a"); } catch (UnsupportedOperationException e) { threw[1] = true; }
        try { state.setNumber("a", 1); } catch (UnsupportedOperationException e) { threw[2] = true; }
        check(threw[0] && threw[1] && threw[2], "UiState widget methods default to a clear UnsupportedOperationException");
        var canvas = new dev.danielstephenson.arbor.api.UiCanvas() {
            public int width() { return 1; }
            public int height() { return 1; }
            public int textWidth(String t) { return 0; }
            public int lineHeight() { return 9; }
            public void fill(int x, int y, int w, int h, int c) { }
            public void fillGradient(int x, int y, int w, int h, int t, int b) { }
            public void outline(int x, int y, int w, int h, int c) { }
            public void text(String t, int x, int y, int c, boolean sh, float sc) { }
            public void texture(String id, int x, int y, int w, int h, float u, float v, int rw, int rh, int tw, int th) { }
            public void item(String id, int x, int y) { }
        };
        Runnable[] ops = {canvas::push, canvas::pop, () -> canvas.translate(1, 1), () -> canvas.scale(1, 1), () -> canvas.rotate(1),
                () -> canvas.pushClip(0, 0, 1, 1), canvas::popClip, () -> canvas.player(0, 0, 1, 1, 1, 0, 0)};
        boolean poseThrows = true;
        for (Runnable op : ops) {
            try { op.run(); poseThrows = false; } catch (UnsupportedOperationException e) { poseThrows &= e.getMessage().contains("needs Arbor 0.7.0 or later"); }
        }
        check(poseThrows, "UiCanvas pose, clip and player methods default to a clear UnsupportedOperationException");
        uiImages();
    }

    /** U1c: images, tooltips, conditions, record compatibility. */
    private static void uiImages() throws Exception {
        byte[] png = png(32, 32);
        check(UiImages.problem(png) == null, "a 32x32 PNG header passes");
        check(UiImages.problem(png(UiLimits.MAX_IMAGE_SIDE, UiLimits.MAX_IMAGE_SIDE)) == null, "a PNG of exactly the largest side passes");
        check(UiImages.problem(png(UiLimits.MAX_IMAGE_SIDE + 1, 8)) != null, "a PNG one pixel too wide is refused");
        check(UiImages.problem(png(8, UiLimits.MAX_IMAGE_SIDE + 1)) != null, "a PNG one pixel too tall is refused");
        check(UiImages.problem(png(0, 8)) != null, "a PNG of width 0 is refused");
        check(UiImages.problem(png(0x7FFFFFFF, 0x7FFFFFFF)) != null, "a huge PNG header is refused before decoding");
        check(UiImages.problem(null) != null && UiImages.problem(new byte[0]) != null, "missing bytes are refused");
        check(UiImages.problem(new byte[UiLimits.MAX_IMAGE_BYTES + 1]) != null, "over the byte limit is refused");
        check(UiImages.problem("this is not a png at all, just some text of enough length".getBytes()) != null, "text is not a PNG");
        byte[] broken = png.clone();
        broken[13] = 'X';
        check(UiImages.problem(broken) != null, "a PNG without IHDR is refused");
        check(UiImages.key(png, 64, 64).equals(UiImages.key(png.clone(), 64, 64)), "same bytes and size give the same texture key");
        check(!UiImages.key(png, 64, 64).equals(UiImages.key(png, 32, 32)), "another shown size gives another texture key");

        Path jar = work.resolve("resource-test.jar");
        try (var zip = new java.util.zip.ZipOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new java.util.zip.ZipEntry("pics/a.png"));
            zip.write(png);
            zip.closeEntry();
            zip.putNextEntry(new java.util.zip.ZipEntry("dir/"));
            zip.closeEntry();
        }
        check(java.util.Arrays.equals(ModResources.read(jar, "pics/a.png"), png), "a file of the mod's own jar is read");
        check(ModResources.read(jar, "pics/missing.png") == null, "a missing file is null");
        check(ModResources.read(jar, "dir/") == null && ModResources.read(jar, "dir") == null, "a directory is null");
        check(ModResources.read(jar, "../a.png") == null && ModResources.read(jar, "/pics/a.png") == null
                && ModResources.read(jar, "pics/../pics/a.png") == null && ModResources.read(jar, "pics\\a.png") == null
                && ModResources.read(jar, "") == null && ModResources.read(jar, null) == null, "unsafe paths are null");

        var ctx = ctxProxy(null);
        check(unsupported(() -> Ui.image(ctx, "pics/a.png", 8, 8)) && unsupported(() -> ctx.resource("x")),
                "ModContext.resource defaults to UnsupportedOperationException ('needs Arbor 0.7.0 or later')");
        var jarCtx = ctxProxy(jar);
        var image = Ui.image(jarCtx, "pics/a.png", 64, 64);
        check(image.kind() == dev.danielstephenson.arbor.api.Node.Kind.IMAGE && image.data().length == png.length
                && image.width() == 64 && image.height() == 64 && image.selected() == 1, "Ui.image reads the bytes now");
        var missing = Ui.image(jarCtx, "pics/none.png", 16, 16);
        check(missing.data().length == 0 && UiScreen.validate(missing).isEmpty(), "a missing image is a valid node (placeholder at runtime)");
        check(Ui.image("minecraft:textures/gui/title/minecraft.png", 32, 8).selected() == 0, "a vanilla texture id is accepted");
        check(rejects(() -> Ui.image("Not A Texture", 8, 8)) && rejects(() -> Ui.image("no_namespace", 8, 8)), "bad texture ids are rejected");
        check(rejects(() -> Ui.image("minecraft:textures/a.png", 0, 8)) && rejects(() -> Ui.image(jarCtx, "pics/a.png", 8, UiLimits.MAX_IMAGE_DISPLAY + 1)),
                "display sizes outside 1..max are rejected");
        var many = new dev.danielstephenson.arbor.api.Node[UiLimits.MAX_IMAGES_PER_SCREEN + 1];
        java.util.Arrays.fill(many, Ui.image("minecraft:textures/a.png", 8, 8));
        check(rejects(() -> UiScreen.validate(Ui.column(many))), "more images than the per-screen limit are rejected");
        check(UiScreen.validate(Ui.column(java.util.Arrays.copyOf(many, UiLimits.MAX_IMAGES_PER_SCREEN))).isEmpty(), "exactly the per-screen limit passes");
        var big = new dev.danielstephenson.arbor.api.Node(dev.danielstephenson.arbor.api.Node.Kind.IMAGE, null, "x.png", "", 0, 8, 8,
                java.util.List.of(), 0, 0, 0, 0, java.util.List.of(), java.util.List.of(), 1, new byte[UiLimits.MAX_IMAGE_BYTES + 1], "", "", "");
        check(rejects(() -> UiScreen.validate(big)), "validate rejects image bytes over the limit");

        var tip = Ui.button("b", "B").tooltip("hello");
        check(tip.tooltip().equals("hello") && tip.id().equals("b") && tip.text().equals("B"), "tooltip is a copy that keeps the rest");
        check(tip.width(50).tooltip().equals("hello") && tip.enabledIf("b").tooltip().equals("hello"), "later copies keep the tooltip");
        check(rejects(() -> tip.tooltip("x".repeat(UiLimits.MAX_TEXT + 1))) && rejects(() -> tip.tooltip(null)), "bad tooltips are rejected");
        var cond = Ui.column(Ui.toggle("t", "T", false), Ui.button("go", "Go").enabledIf("t"), Ui.label("x").visibleIf("!t"));
        check(UiScreen.validate(cond).size() == 2, "a tree with conditions on existing ids is valid");
        check(rejects(() -> UiScreen.validate(Ui.column(Ui.button("go", "Go").enabledIf("nothing")))), "a condition naming no widget is rejected");
        check(rejects(() -> Ui.button("go", "Go").enabledIf("Bad Id")) && rejects(() -> Ui.button("go", "Go").visibleIf("!!x")), "bad condition syntax is rejected");
        check(Ui.button("go", "Go").enabledIf("x").enabledIf("").enabledIf().isEmpty(), "an empty condition removes it");
        // the 15-argument constructor of before U1c still works and leaves the new fields empty
        var old = new dev.danielstephenson.arbor.api.Node(dev.danielstephenson.arbor.api.Node.Kind.BUTTON, "o", "O", "", 0, 0, 0,
                java.util.List.of(), 0, 0, 0, 0, java.util.List.of(), java.util.List.of(), 0);
        check(old.data().length == 0 && old.tooltip().isEmpty() && old.enabledIf().isEmpty() && old.visibleIf().isEmpty(), "the pre-U1c Node constructor still works");
    }

    private static boolean unsupported(Runnable r) {
        try {
            r.run();
            return false;
        } catch (UnsupportedOperationException e) {
            return e.getMessage().contains("needs Arbor 0.7.0 or later");
        }
    }

    /** A PNG signature plus an IHDR chunk header claiming {@code w} by {@code h} (enough for the header check). */
    private static byte[] png(int w, int h) {
        byte[] b = new byte[40];
        byte[] magic = {(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A, 0, 0, 0, 13, 'I', 'H', 'D', 'R'};
        System.arraycopy(magic, 0, b, 0, magic.length);
        for (int i = 0; i < 4; i++) {
            b[16 + i] = (byte) (w >>> (24 - 8 * i));
            b[20 + i] = (byte) (h >>> (24 - 8 * i));
        }
        return b;
    }

    // ---- pure pieces ----

    private static void versions() {
        check(Versions.compare("1.2.0", "1.10.0") < 0, "1.2.0 < 1.10.0");
        check(Versions.compare("1.0", "1.0.0") == 0, "missing parts are 0");
        check(Versions.compare("2.0.0-beta", "1.9.9") > 0, "suffix ignored");
        check(Versions.valid("0.1.0") && !Versions.valid("abc") && !Versions.valid("1..2"), "version syntax");
    }

    private static void bridgeJarCheck() throws Exception {
        Path dir = work.resolve("bridge-check");
        Files.createDirectories(dir);
        Path agent = dir.resolve("arbor-agent.jar");
        check(ArborAgent.missingBridge(agent).equals(dir.resolve("arbor-bridge.jar")), "missing bridge is reported by path");
        Files.writeString(dir.resolve("arbor-bridge.jar"), "x");
        check(ArborAgent.missingBridge(agent) == null, "bridge beside the agent passes");
    }

    private static void descriptors() {
        ModInfo i = ModDescriptor.parse("id=a\nversion=1.2.3\nname=A Mod\ndescription=Does things\nauthors=Ann, Bob\n"
                + "requires-arbor=0.1.0\ndepends=b>=1.0, c\noptional-depends=d>=2\n");
        check(i.id().equals("a") && i.version().equals("1.2.3") && i.name().equals("A Mod"), "descriptor basics " + i);
        check(i.authors().equals(List.of("Ann", "Bob")), "authors " + i.authors());
        check(i.depends().size() == 2 && i.depends().get(0).minVersion().equals("1.0") && i.depends().get(1).minVersion() == null,
                "depends " + i.depends());
        check(i.optionalDepends().get(0).id().equals("d"), "optional-depends");
        ModInfo bare = ModDescriptor.parse("id=x\n");
        check(bare.version().equals("unknown") && bare.name().equals("x") && bare.depends().isEmpty(), "defaults");
        for (String bad : List.of("version=1.0\n", "id=x\nversion=oops\n", "id=x\ndepends=>=1\n", "id=x\nrequires-arbor=zz\n")) {
            boolean threw = false;
            try {
                ModDescriptor.parse(bad);
            } catch (IllegalArgumentException e) {
                threw = true;
            }
            check(threw, "bad descriptor rejected: " + bad.strip());
        }
    }

    private static ModResolver.Candidate c(String text) {
        return new ModResolver.Candidate(ModDescriptor.parse(text), null);
    }

    private static List<String> ids(List<ModResolver.Candidate> l) {
        return l.stream().map(ModResolver.Candidate::id).toList();
    }

    private static void resolver() {
        List<String> log = new ArrayList<>();
        // order: dependencies first, ties by id; an optional dependency that is present also orders
        var ok = ModResolver.resolve(List.of(c("id=zeta\ndepends=alpha\n"), c("id=mid\noptional-depends=zeta,absent\n"),
                c("id=alpha\n"), c("id=beta\n")), "0.1.0", log::add);
        check(ids(ok).equals(List.of("alpha", "beta", "zeta", "mid")), "order " + ids(ok));
        check(log.isEmpty(), "nothing logged for a good set: " + log);

        log.clear();
        var res = ModResolver.resolve(List.of(
                c("id=dup\nversion=1\n"), c("id=dup\nversion=2\n"),
                c("id=new\nrequires-arbor=0.2.0\n"),
                c("id=lib\nversion=1.0.0\n"), c("id=old\ndepends=lib>=2.0\n"), c("id=gone\ndepends=nope\n"),
                c("id=after-gone\ndepends=gone\n"),
                c("id=cyc-a\ndepends=cyc-b\n"), c("id=cyc-b\ndepends=cyc-c\n"), c("id=cyc-c\ndepends=cyc-a\n"),
                c("id=on-cycle\ndepends=cyc-a\n"), c("id=fine\ndepends=lib\n")), "0.1.0", log::add);
        check(ids(res).equals(List.of("dup", "lib", "fine")), "survivors " + ids(res));
        check(res.get(0).info().version().equals("1"), "first duplicate wins");
        check(log.size() == 9, "one line per rejected mod (9): " + log);
        check(log.stream().anyMatch(l -> l.startsWith("mod dup not loaded: duplicate id")), "duplicate line");
        check(log.stream().anyMatch(l -> l.equals("mod new not loaded: needs Arbor 0.2.0 or newer, this is 0.1.0")), "too-new line");
        check(log.stream().anyMatch(l -> l.equals("mod old not loaded: dependency lib>=2.0 is only version 1.0.0")), "too-old line");
        check(log.stream().anyMatch(l -> l.equals("mod gone not loaded: missing dependency nope")), "missing line");
        check(log.stream().anyMatch(l -> l.equals("mod after-gone not loaded: missing dependency gone")), "transitive line");
        check(log.stream().anyMatch(l -> l.startsWith("mod cyc-b not loaded: dependency cycle between cyc-a, cyc-b, cyc-c")), "cycle line");
        check(log.stream().anyMatch(l -> l.equals("mod on-cycle not loaded: missing dependency cyc-a")), "dependent of a cycle");
    }

    private static void services() {
        ServiceRegistry r = new ServiceRegistry();
        PrintStream real = System.out;
        System.setOut(new PrintStream(new ByteArrayOutputStream(), true));
        try {
            r.forMod("p").provide(CharSequence.class, "hello");
            check(r.forMod("q").lookup(CharSequence.class).orElseThrow().equals("hello"), "lookup finds the provided service");
            check(r.forMod("q").lookup(Runnable.class).isEmpty(), "unknown service: empty");
            boolean threw = false;
            try {
                r.forMod("q").provide(CharSequence.class, "other");
            } catch (IllegalStateException e) {
                threw = e.getMessage().contains("already provided by mod p");
            }
            check(threw, "second provider refused");
            r.removeAll("p");
            check(r.forMod("q").lookup(CharSequence.class).isEmpty(), "removeAll drops a mod's services");
        } finally {
            System.setOut(real);
        }
    }

    /** A5: named data files, atomic multi-key writes, players with data. */
    private static void data() throws Exception {
        Path dir = work.resolve("data");
        Files.createDirectories(dir.resolve("mods"));
        CommandRegistry commands = new CommandRegistry();
        ModLoader loader = new ModLoader(dir.resolve("mods"), Side.SERVER, new EventBus(commands), commands);
        ModLogger quiet = new ModLogger() {
            @Override public void info(String message) { }
            @Override public void warn(String message) { }
        };
        ModContext ctx = loader.context("d", quiet, null);
        Path modData = dir.resolve("arbor-data/d");

        var claims = ctx.data("claims");
        check(claims == ctx.data("claims"), "same name, same store");
        check(ctx.data("server") == ctx.serverData(), "data(\"server\") is serverData()");
        var changes = new java.util.LinkedHashMap<String, String>();
        changes.put("next", "3");
        changes.put("claim.1", "a");
        changes.put("claim.2", "b");
        changes.put("gone", null);
        claims.setAll(changes);
        check(Files.exists(modData.resolve("claims.properties")), "named file written");
        String text = Files.readString(modData.resolve("claims.properties"));
        check(text.contains("next=3") && text.contains("claim.1=a") && text.contains("claim.2=b"), "setAll wrote every key: " + text);
        claims.setAll(java.util.Map.of("claim.1", "a"));
        check(Files.readString(modData.resolve("claims.properties")).equals(text), "an unchanged setAll leaves the file");
        var nulls = new java.util.HashMap<String, String>();
        nulls.put(null, "x");
        boolean threw = false;
        try {
            claims.setAll(nulls);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        check(threw && claims.keys().size() == 3, "null key refused, nothing changed");
        claims.removeAll(List.of("claim.1", "claim.2", "never"));
        check(claims.keys().equals(java.util.Set.of("next")), "removeAll: " + claims.keys());
        claims.removeAll(List.of("next"));
        check(!Files.exists(modData.resolve("claims.properties")), "an emptied store deletes its file");
        for (String bad : new String[] {"", "../x", "A", "a/b", "a.b", "x".repeat(65)}) {
            threw = false;
            try {
                ctx.data(bad);
            } catch (IllegalArgumentException e) {
                threw = true;
            }
            check(threw, "bad data name refused: " + bad);
        }

        check(ctx.knownPlayers().isEmpty(), "no players yet");
        java.util.UUID a = java.util.UUID.randomUUID();
        java.util.UUID b = java.util.UUID.randomUUID();
        ctx.playerData(a).set("power", "5");
        ctx.playerData(b);                         // opened, never written: not known
        Files.writeString(modData.resolve("players/not-a-uuid.properties"), "x=1\n");
        Files.writeString(modData.resolve("players/1-1-1-1-1.properties"), "x=1\n");   // parses, not canonical
        check(ctx.knownPlayers().equals(java.util.Set.of(a)), "known: " + ctx.knownPlayers());
        java.util.UUID c = java.util.UUID.randomUUID();
        Files.writeString(modData.resolve("players/" + c + ".properties"), "power=2\n");   // from an earlier run
        check(ctx.knownPlayers().equals(java.util.Set.of(a, c)), "file from an earlier run is known: " + ctx.knownPlayers());
        ctx.playerData(a).remove("power");
        check(ctx.knownPlayers().equals(java.util.Set.of(c)), "a player with no data left is not known: " + ctx.knownPlayers());
        check(loader.context("other", quiet, null).knownPlayers().isEmpty(), "players are per mod");
        check(!ctx.playerSave(null).supported() && ctx.playerSave(null).get("purse").isEmpty() && !ctx.playerSave(null).flush(),
                "playerSave for no player / a non-game player is unsupported, reads empty, never throws");
    }

    /** D1: the strict JSON reader. */
    private static void json() {
        check(Json.parse("{\"a\":[1,-2,3.5,1e2,true,false,null,\"x\\u00e9\\n\"]}").toString().equals("{a=[1, -2, 3.5, 100.0, true, false, null, x\u00e9\n]}"), "json values");
        check(Json.parse("\uFEFF {} ") instanceof Map<?, ?> m && m.isEmpty(), "BOM and whitespace");
        for (String bad : List.of("", "{", "{\"a\":1,}", "[1,]", "{'a':1}", "{\"a\":1}{}", "// c\n{}", "{\"a\":1,\"a\":2}", "[01]", "[1.]", "[\"a\tb\"]",
                "[\"\\q\"]", "nul", "[NaN]", "{\"a\" 1}", "[".repeat(100))) {
            try {
                Json.parse(bad);
                check(false, "should be rejected: " + bad);
            } catch (IllegalArgumentException e) {
                check(e.getMessage().startsWith("invalid JSON at line "), "readable position for " + bad + ": " + e.getMessage());
            }
        }
        try {
            Json.parse("{\n  \"a\": 1,\n  \"b\": ?\n}");
        } catch (IllegalArgumentException e) {
            check(e.getMessage().contains("line 3, column 8"), "error position " + e.getMessage());
        }
    }

    private static String rejected(String json) {
        try {
            DataMod.parse("m/arbor-mod.json", json);
            return null;
        } catch (DataMod.Invalid e) {
            return e.getMessage();
        }
    }

    /** D1: data mod validation, then the loader discovering folders and jars next to code mods. */
    private static void dataMods() throws Exception {
        String good = "{\"id\":\"dm\",\"version\":\"1.2.0\",\"name\":\"Dm\",\"items\":{\"gem\":{\"stand-in\":\"minecraft:emerald\",\"name\":\"Gem\","
                + "\"lore\":[\"a\"],\"food\":{\"nutrition\":2,\"saturation\":1.5,\"effects\":[{\"id\":\"minecraft:speed\",\"seconds\":5}]}}},"
                + "\"recipes\":{\"r1\":{\"result\":\"gem\",\"pattern\":[\"AA\"],\"key\":{\"A\":\"minecraft:stick\"}},"
                + "\"r2\":{\"result\":\"minecraft:bread\",\"count\":2,\"ingredients\":[\"#minecraft:planks\"]}},"
                + "\"commands\":{\"hi\":{\"reply\":\"x\",\"permission\":2,\"aliases\":[\"hey\"],\"give\":{\"item\":\"gem\"}}},"
                + "\"rules\":[{\"on\":\"player-join\",\"message\":\"hi\"},{\"on\":\"block-break\",\"block\":\"minecraft:dirt\",\"cancel\":true}]}";
        DataMod ok = DataMod.parse("m/arbor-mod.json", good);
        check(ok.info.id().equals("dm") && ok.info.version().equals("1.2.0") && ok.items.size() == 1 && ok.recipes.size() == 2
                && ok.commands.size() == 1 && ok.rules.size() == 2, "valid data mod parsed");
        check(ok.items.get("gem").food() != null && ok.items.get("gem").food().effects().size() == 1, "food and effect read");
        check(ok.recipes.get("r1").result().equals("dm:gem") && ok.recipes.get("r2").result().equals("minecraft:bread"), "recipe results resolved");
        check(ok.rules.get(0).name().equals("rule-0"), "unnamed rule named by position");
        String minimal = "{\"id\":\"tiny\"}";
        check(DataMod.parse("m", minimal).info.version().equals("unknown"), "only an id is required");

        String e1 = rejected("{\"id\":\"Bad Id\"}");
        check(e1 != null && e1.equals("m/arbor-mod.json: $.id: must be 1 to 64 of a-z 0-9 _ - : Bad Id"), "bad id: " + e1);
        check(rejected("[]").contains("$: the file must be a JSON object"), "not an object");
        check(rejected("{\"id\":").startsWith("m/arbor-mod.json: invalid JSON at line 1"), "syntax error carries the file");
        check(rejected("{\"version\":\"1\"}").contains("$.id: required"), "id required");
        String e2 = rejected("{\"id\":\"x\",\"itms\":{}}");
        check(e2.contains("$.itms: unknown key"), "typo in a key: " + e2);
        String e3 = rejected("{\"id\":\"x\",\"items\":{\"a\":{\"stand-in\":\"minecraft:stick\",\"max-stack\":500}}}");
        check(e3.contains("$.items.a.max-stack: must be a whole number from 1 to 99: 500"), "range error with path: " + e3);
        String e4 = rejected("{\"id\":\"x\",\"items\":{\"a\":{\"name\":\"n\"}}}");
        check(e4.contains("$.items.a.stand-in: required"), "stand-in required: " + e4);
        String e5 = rejected("{\"id\":\"x\",\"recipes\":{\"r\":{\"result\":\"nope\",\"ingredients\":[\"minecraft:stick\"]}}}");
        check(e5.contains("$.recipes.r.result: no item named \"nope\""), "undefined result: " + e5);
        String e6 = rejected("{\"id\":\"x\",\"recipes\":{\"r\":{\"result\":\"minecraft:stick\",\"pattern\":[\"A\"],\"key\":{},\"ingredients\":[\"minecraft:stick\"]}}}");
        check(e6.contains("give exactly one of"), "shaped and shapeless: " + e6);
        String e7 = rejected("{\"id\":\"x\",\"recipes\":{\"r\":{\"result\":\"minecraft:stick\",\"pattern\":[\"AB\"],\"key\":{\"A\":\"minecraft:stick\"}}}}");
        check(e7.contains("no key for 'B'"), "missing pattern key: " + e7);
        String e8 = rejected("{\"id\":\"x\",\"commands\":{\"Bad Name\":{\"reply\":\"x\"},\"empty\":{}}}");
        check(e8.contains("$.commands.Bad Name: a command name") && e8.contains("$.commands.empty: a command needs"), "command errors: " + e8);
        String e9 = rejected("{\"id\":\"x\",\"rules\":[{\"on\":\"explode\",\"message\":\"x\"},{\"on\":\"player-join\",\"cancel\":true},{\"on\":\"block-break\"}]}");
        check(e9.contains("$.rules[0].on: must be one of") && e9.contains("$.rules[1]: \"block\", \"dimension\" and \"cancel\" are only")
                && e9.contains("$.rules[2]: a rule needs at least one"), "rule errors: " + e9);
        StringBuilder many = new StringBuilder("{\"id\":\"x\"");
        for (int i = 0; i < 12; i++) {
            many.append(",\"k").append(i).append("\":1");
        }
        check(rejected(many + "}").endsWith("; and 4 more"), "error list is capped");

        // the loader: folders and jars beside code mods; a bad one is skipped, the rest load
        Path dir = work.resolve("datamods");
        Path mods = Files.createDirectories(dir.resolve("mods"));
        Files.writeString(Files.createDirectories(mods.resolve("good-folder")).resolve(DataMod.FILE), good);
        Files.writeString(Files.createDirectories(mods.resolve("bad folder")).resolve(DataMod.FILE),
                "{\"id\":\"bad-one\",\"items\":{\"a\":{\"stand-in\":\"minecraft:stick\",\"colour\":1}}}");
        Files.writeString(Files.createDirectories(mods.resolve("broken json")).resolve(DataMod.FILE), "{\"id\": ");
        Files.createDirectories(mods.resolve("not-a-mod"));   // a folder without arbor-mod.json is ignored
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(mods.resolve("in-jar.jar")))) {
            put(out, DataMod.FILE, "{\"id\":\"jar-data\",\"version\":\"2.0.0\",\"depends\":[\"dm>=1.0\"],\"commands\":{\"j\":{\"reply\":\"j\"}}}".getBytes());
        }
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(mods.resolve("bad-jar.jar")))) {
            put(out, DataMod.FILE, "{\"id\":\"bad-jar\",\"commands\":{\"j\":{}}}".getBytes());
        }
        CommandRegistry commands = new CommandRegistry();
        EventBus bus = new EventBus(commands);
        List<String> loaded = new ArrayList<>();
        String out = loadOutput(dir, loaded, bus, commands);
        check(loaded.equals(List.of("dm", "jar-data")), "data mods loaded: " + loaded + "\n" + out);
        check(out.contains("loaded mod dm 1.2.0") && out.contains("[arbor/dm] data mod: 1 item(s), 2 recipe(s), 1 command(s), 2 rule(s)"), "data mod loaded line\n" + out);
        check(out.contains("mod bad-one not loaded: bad folder/arbor-mod.json: $.items.a.colour: unknown key"), "bad data mod line\n" + out);
        check(out.contains("mod broken_json not loaded: broken json/arbor-mod.json: invalid JSON at line 1"), "unparsable data mod line\n" + out);
        check(out.contains("mod bad-jar not loaded: bad-jar.jar/arbor-mod.json: $.commands.j: a command needs"), "bad data jar line\n" + out);
        Map<String, String> notLoaded = new java.util.HashMap<>();
        bus.modRegistry().notLoaded().forEach(n -> notLoaded.put(n.id(), n.reason()));
        check(notLoaded.keySet().equals(java.util.Set.of("bad-one", "broken_json", "bad-jar")), "mods screen not-loaded list: " + notLoaded);
        check(bus.modRegistry().mods().stream().anyMatch(i -> i.id().equals("dm") && i.name().equals("Dm")), "data mod is in the mod list");
    }

    // ---- the real test mod jars ----

    private static String loadOutput(Path dir, List<String> loadedOut, EventBus bus, CommandRegistry commands) throws Exception {
        PrintStream real = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setOut(new PrintStream(captured, true));
        try {
            loadedOut.addAll(new ModLoader(dir.resolve("mods"), Side.SERVER, bus, commands).loadAll());
        } finally {
            System.setOut(real);
        }
        return captured.toString();
    }

    private static void realJars(Path testMods) throws Exception {
        Path dir = work.resolve("real");
        Files.createDirectories(dir.resolve("mods"));
        for (String n : List.of("svc-provider", "svc-consumer", "broken-load", "broken-listener", "missing-dep", "needs-newer")) {
            Files.copy(testMods.resolve(n + ".jar"), dir.resolve("mods").resolve(n + ".jar"));
        }
        CommandRegistry commands = new CommandRegistry();
        EventBus bus = new EventBus(commands);
        List<String> loaded = new ArrayList<>();
        String out = loadOutput(dir, loaded, bus, commands);
        check(loaded.equals(List.of("broken-listener", "svc-provider", "svc-consumer")), "loaded in order: " + loaded + "\n" + out);
        check(out.contains("[arbor/svc-consumer] service says: Hello, consumer (from svc-provider)"), "consumer called the provider's service\n" + out);
        check(out.contains("[arbor/svc-consumer] provider is Test Provider 1.2.0 by [Arbor tests]"), "consumer read the provider's metadata\n" + out);
        check(out.contains("[arbor] mod broken-load failed in onLoad: java.lang.IllegalStateException: deliberate failure in onLoad"), "broken onLoad line\n" + out);
        check(out.contains("[arbor] mod missing-dep not loaded: missing dependency no-such-mod"), "missing dependency line\n" + out);
        check(out.contains("[arbor] mod needs-newer not loaded: needs Arbor 9.0.0 or newer, this is " + Versions.ARBOR), "too-new line\n" + out);
        check(!out.contains("THIS MUST NOT RUN"), "rejected mods never ran");
        check(out.indexOf("loaded mod svc-provider") < out.indexOf("loaded mod svc-consumer"), "provider loads before consumer");
        // the Mods screen lists every mod that was found but not loaded, with the reason
        Map<String, String> notLoaded = new java.util.HashMap<>();
        bus.modRegistry().notLoaded().forEach(n -> notLoaded.put(n.id(), n.reason()));
        check(notLoaded.get("missing-dep").equals("missing dependency no-such-mod"), "not-loaded missing-dep " + notLoaded);
        check(notLoaded.get("needs-newer").startsWith("needs Arbor 9.0.0"), "not-loaded needs-newer " + notLoaded);
        check(notLoaded.get("broken-load").startsWith("failed while loading: java.lang.IllegalStateException"), "not-loaded broken-load " + notLoaded);
        check(notLoaded.size() == 3, "only the three rejected mods: " + notLoaded);
        check(bus.modRegistry().modsDir().equals(dir.resolve("mods").toAbsolutePath().normalize()), "mods dir recorded");
        check(ModsMenu.entry(new ModRegistry.Info("kdr", "Kills and Deaths", "0.1.0")).equals("Kills and Deaths\u00a77  v0.1.0  kdr\u00a7r"), "entry line");
        check(ModsMenu.entry(new ModRegistry.Info("x", "x", "")).equals("x\u00a77\u00a7r"), "bare entry line");
        check(ModsMenu.shorten("a".repeat(100)).length() == 70 && ModsMenu.shorten(" short ").equals("short"), "reason shortened");

        // isolation: a listener that throws every tick, a task and a later listener that must still run
        ArborBridge.install(bus);
        AtomicInteger seen = new AtomicInteger();
        bus.events("probe").onTick(s -> seen.incrementAndGet());
        PrintStream real = System.out;
        ByteArrayOutputStream captured = new ByteArrayOutputStream();
        System.setOut(new PrintStream(captured, true));
        try {
            Object server = new Object();
            for (int i = 0; i < 100; i++) {
                ArborBridge.fire(HookPoint.SERVER_TICK, server);
            }
        } finally {
            System.setOut(real);
        }
        String ticks = captured.toString();
        check(seen.get() == 100, "other listeners keep running: " + seen.get());
        check(ModFailures.count("broken-listener", HookPoint.SERVER_TICK) == 100, "100 tick failures counted");
        check(count(ticks, "mod broken-listener failed in " + HookPoint.SERVER_TICK) == 3, "rate limited: first, 10th, 100th only\n" + ticks);
        check(ticks.contains("mod broken-listener failed in server_tick: java.lang.IllegalStateException: deliberate failure in a tick listener"),
                "tick failure line\n" + ticks);
        check(ModFailures.count("broken-listener", "scheduled task") == 5 && count(ticks, "failed in scheduled task") == 1,
                "scheduled task failed 5 times in 100 ticks, logged once\n" + ticks);
        check(bus.network("x") != null, "bus still usable");
    }

    // ---- generated jars ----

    private static void generatedJars() throws Exception {
        // a diamond, a duplicate id in two jars, a dependency whose onLoad fails, and a too-old dependency
        Path dir = work.resolve("generated");
        Files.createDirectories(dir.resolve("mods"));
        Map<String, String> mods = new java.util.LinkedHashMap<>();
        mods.put("base", "id=base\nversion=1.5.0\n");
        mods.put("left", "id=left\nversion=1.0.0\ndepends=base>=1.0\n");
        mods.put("right", "id=right\nversion=1.0.0\ndepends=base\n");
        mods.put("top", "id=top\nversion=1.0.0\ndepends=left,right\n");
        mods.put("boom-lib", "id=boom-lib\nversion=1.0.0\n");
        mods.put("needs-boom", "id=needs-boom\nversion=1.0.0\ndepends=boom-lib\n");
        mods.put("wants-newer-base", "id=wants-newer-base\nversion=1.0.0\ndepends=base>=2.0\n");
        mods.put("nodesc", null);
        for (Map.Entry<String, String> m : mods.entrySet()) {
            makeJar(dir.resolve("mods/" + m.getKey() + ".jar"), m.getKey(), m.getValue());
        }
        makeJar(dir.resolve("mods/zz-copy-of-base.jar"), "base", "id=base\nversion=9.9.9\n"); // same id, other jar
        makeJar(dir.resolve("mods/wrong-id.jar"), "wrong-id", "id=something-else\nversion=1.0.0\n");
        makeJar(dir.resolve("mods/bad-desc.jar"), "bad-desc", "id=bad-desc\nversion=not-a-version\n");
        CommandRegistry commands = new CommandRegistry();
        List<String> loaded = new ArrayList<>();
        String out = loadOutput(dir, loaded, new EventBus(commands), commands);
        check(loaded.equals(List.of("base", "left", "nodesc", "right", "top")), "loaded " + loaded + "\n" + out);
        check(out.contains("mod base not loaded: duplicate id"), "duplicate id line\n" + out);
        check(out.contains("mod boom-lib failed in onLoad"), "failing dependency line\n" + out);
        check(out.contains("mod needs-boom not loaded: dependency boom-lib failed to load"), "dependent of a failed mod\n" + out);
        check(out.contains("mod wants-newer-base not loaded: dependency base>=2.0 is only version 1.5.0"), "too-old dependency\n" + out);
        check(out.contains("mod testmod.Mod_wrong_id not loaded: arbor-mod.properties says id something-else but the mod says wrong-id"), "id mismatch\n" + out);
        check(out.contains("mod bad-desc (testmod.Mod_bad_desc) not loaded: bad version not-a-version"), "bad descriptor\n" + out);
        check(out.contains("loaded mod base 1.5.0"), "versioned mod line\n" + out);
        check(out.contains("loaded mod nodesc (testmod.Mod_nodesc)"), "a mod without a descriptor still loads\n" + out);
    }

    /** Compiles the template for {@code id} and packs it, with a descriptor if given, into {@code jar}. */
    private static void makeJar(Path jar, String id, String descriptor) throws Exception {
        String stem = jar.getFileName().toString().replace(".jar", "");
        String cls = "Mod_" + stem.replace('-', '_'); // unique per jar, even when two jars share a mod id
        Path src = work.resolve("src-" + jar.getFileName());
        Path classes = work.resolve("classes-" + jar.getFileName());
        Files.createDirectories(src.resolve("testmod"));
        Files.createDirectories(classes);
        Files.writeString(src.resolve("testmod/" + cls + ".java"),
                Files.readString(template).replace("@CLS@", cls).replace("@ID@", id));
        JavaCompiler javac = ToolProvider.getSystemJavaCompiler();
        int rc = javac.run(null, null, null, "-d", classes.toString(), "-cp", System.getProperty("java.class.path"),
                src.resolve("testmod/" + cls + ".java").toString());
        check(rc == 0, "template compiles for " + id);
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            put(out, "testmod/" + cls + ".class", Files.readAllBytes(classes.resolve("testmod/" + cls + ".class")));
            put(out, "META-INF/services/dev.danielstephenson.arbor.api.ArborMod", ("testmod." + cls + "\n").getBytes());
            if (descriptor != null) {
                put(out, ModDescriptor.FILE, descriptor.getBytes());
            }
        }
    }

    /** A6: food specs are checked, and become exactly the vanilla component JSON the game's codecs decode. */
    private static void food() {
        ItemSpec plain = ItemSpec.stand("minecraft:paper").name("Pie");
        check(plain.food() == null && plain.profileTexture() == null && ItemAccess.foodComponents(plain).isEmpty(),
                "no food, no food components");
        check(new ItemSpec("minecraft:paper", "Pie", null, null, List.of(), 0).equals(plain), "the 0.5 constructor still works");
        ItemSpec pie = plain.food(6, 4.5f).alwaysEdible().eatSeconds(2).useRemainder("minecraft:bowl")
                .consumeEffect("minecraft:speed", 30, 0).consumeEffect("minecraft:luck", 5, 1, 0.5f)
                .model("minecraft:player_head").profileTexture("dGV4dHVyZQ==");
        List<String> json = new ArrayList<>();
        for (String[] c : ItemAccess.foodComponents(pie)) {
            json.add(c[0] + "=" + c[1]);
        }
        check(json.equals(List.of(
                "FOOD={\"nutrition\":6,\"saturation\":4.5,\"can_always_eat\":true}",
                "CONSUMABLE={\"consume_seconds\":2.0,\"animation\":\"eat\",\"on_consume_effects\":["
                        + "{\"type\":\"minecraft:apply_effects\",\"effects\":[{\"id\":\"minecraft:speed\",\"duration\":600,\"amplifier\":0}],\"probability\":1.0},"
                        + "{\"type\":\"minecraft:apply_effects\",\"effects\":[{\"id\":\"minecraft:luck\",\"duration\":100,\"amplifier\":1}],\"probability\":0.5}]}",
                "USE_REMAINDER={\"id\":\"minecraft:bowl\"}",
                "PROFILE={\"properties\":[{\"name\":\"textures\",\"value\":\"dGV4dHVyZQ==\"}]}")), "food component JSON: " + json);
        String drink = ItemAccess.foodComponents(plain.food(0, 0).drink()).get(1)[1];
        check(drink.contains("\"animation\":\"drink\"") && drink.contains("entity.generic.drink"), "drink: " + drink);
        check(pie.food().effects().size() == 2 && plain.food(1, 1).food().seconds() == ItemSpec.Food.DEFAULT_SECONDS, "defaults");
        String[][] bad = {{"needs food first"}, {"nutrition"}, {"saturation"}, {"seconds"}, {"remainder"}, {"effect id"},
                {"effect seconds"}, {"amplifier"}, {"chance"}, {"texture"}, {"infinite saturation"}};
        List<Runnable> attempts = List.of(
                () -> plain.alwaysEdible(),
                () -> plain.food(-1, 0),
                () -> plain.food(1, -1),
                () -> plain.food(1, 1).eatSeconds(0),
                () -> plain.food(1, 1).useRemainder("Bowl"),
                () -> plain.food(1, 1).consumeEffect("speed\"", 1, 0),
                () -> plain.food(1, 1).consumeEffect("minecraft:speed", 0, 0),
                () -> plain.food(1, 1).consumeEffect("minecraft:speed", 1, 256),
                () -> plain.food(1, 1).consumeEffect("minecraft:speed", 1, 0, 1.5f),
                () -> plain.profileTexture("not\"base64"),
                () -> plain.food(1, Float.POSITIVE_INFINITY));
        for (int i = 0; i < attempts.size(); i++) {
            boolean refused;
            try {
                attempts.get(i).run();
                refused = false;
            } catch (IllegalArgumentException | IllegalStateException e) {
                refused = true;
            }
            check(refused, "bad food spec refused: " + bad[i][0]);
        }
    }

    /** A7: recipe specs are checked, and become the vanilla recipe JSON; a virtual result carries its item's components. */
    private static void recipes() {
        RecipeSpec pie = RecipeSpec.shaped("demo:pie", 2, "ww", "b ").key('w', "minecraft:wheat").key('b', "#minecraft:planks").checked();
        check(RecipePacks.json(pie, "{}").equals("{\"type\":\"minecraft:crafting_shaped\",\"pattern\":[\"ww\",\"b \"],"
                + "\"key\":{\"b\":\"#minecraft:planks\",\"w\":\"minecraft:wheat\"},\"result\":{}}"), "shaped JSON " + RecipePacks.json(pie, "{}"));
        RecipeSpec bread = RecipeSpec.shapeless("minecraft:bread", 1, "minecraft:wheat", "minecraft:wheat");
        check(RecipePacks.json(bread, "{}").equals("{\"type\":\"minecraft:crafting_shapeless\","
                + "\"ingredients\":[\"minecraft:wheat\",\"minecraft:wheat\"],\"result\":{}}"), "shapeless JSON");
        ItemSpec pieItem = ItemSpec.stand("minecraft:pumpkin_pie").name("Berry \"Pie\"").lore("tasty").maxStack(16).food(6, 4.5f);
        ItemHandle handle = new ItemHandle() {
            public String id() { return "demo:pie"; }
            public ItemSpec spec() { return pieItem; }
            public boolean give(dev.danielstephenson.arbor.api.Player p, int n) { return false; }
        };
        RecipePacks packs = new RecipePacks();
        packs.configure(work.resolve("packs"), id -> id.equals("demo:pie") ? Optional.of(handle) : Optional.empty());
        String result = packs.result(pie, id -> false).orElseThrow();
        check(result.startsWith("{\"id\":\"minecraft:pumpkin_pie\",\"count\":2,\"components\":{\"minecraft:custom_data\":{\"arbor_id\":\"demo:pie\"}")
                && result.contains("\"minecraft:item_name\":{\"text\":\"Berry \\\"Pie\\\"\"}")
                && result.contains("\"minecraft:lore\":[{\"text\":\"tasty\"}]") && result.contains("\"minecraft:max_stack_size\":16")
                && result.contains("\"minecraft:food\":{\"nutrition\":6"), "virtual result " + result);
        check(packs.result(bread, id -> id.equals("minecraft:bread")).orElseThrow().equals("{\"id\":\"minecraft:bread\",\"count\":1}"), "vanilla result");
        check(packs.result(RecipeSpec.shapeless("demo:nothing", 1, "minecraft:dirt"), id -> true).isPresent()
                && packs.result(RecipeSpec.shapeless("demo:nothing", 1, "minecraft:dirt"), id -> false).isEmpty(), "unknown result left out");
        packs.add("demo", "demo:pie_recipe", pie);
        packs.add("demo", "demo:bad", RecipeSpec.shapeless("demo:nothing", 1, "minecraft:dirt"));
        Map<String, String> files = packs.files("demo", id -> false);
        check(files.keySet().equals(java.util.Set.of("pack.mcmeta", "data/demo/recipe/pie_recipe.json"))
                && files.get("pack.mcmeta").contains("\"min_format\":121"), "pack files " + files.keySet());
        // Unknown ingredient ids (0.8.0: the whole server stopped on one). The game knows wheat, dirt, speed and bowl only.
        java.util.Set<String> gameItems = java.util.Set.of("minecraft:wheat", "minecraft:dirt", "minecraft:bread", "minecraft:pumpkin_pie", "minecraft:bowl");
        java.util.Set<String> gameEffects = java.util.Set.of("minecraft:speed");
        RecipePacks bad = new RecipePacks();
        bad.configure(work.resolve("packs2"), id -> id.equals("demo:pie") ? Optional.of(handle) : Optional.empty());
        bad.add("demo", "demo:good", RecipeSpec.shapeless("minecraft:bread", 1, "minecraft:wheat", "#demo:any_tag"));
        bad.add("demo", "demo:typo_shapeless", RecipeSpec.shapeless("minecraft:bread", 1, "minecraft:whaet"));
        bad.add("demo", "demo:typo_shaped", RecipeSpec.shaped("minecraft:bread", 1, "ab").key('a', "minecraft:wheat").key('b', "minecraft:whaet"));
        bad.add("demo", "demo:air", RecipeSpec.shapeless("minecraft:bread", 1, "minecraft:air"));
        bad.add("demo", "demo:virtual_ok", RecipeSpec.shapeless("demo:pie", 1, "minecraft:dirt"));
        Map<String, String> badFiles = bad.files("demo", gameItems::contains, gameItems::contains, gameEffects::contains);
        check(badFiles.keySet().equals(java.util.Set.of("pack.mcmeta", "data/demo/recipe/good.json", "data/demo/recipe/virtual_ok.json")),
                "bad ingredients left out, tag and good recipes kept: " + badFiles.keySet());
        ItemSpec soup = ItemSpec.stand("minecraft:bread").food(4, 2f).useRemainder("minecraft:bowl").consumeEffect("minecraft:speed", 10, 0);
        ItemSpec[] current = {soup};
        RecipePacks vp = new RecipePacks();
        vp.configure(work.resolve("packs3"), id -> id.equals("demo:soup") ? Optional.of(new ItemHandle() {
            public String id() { return "demo:soup"; }
            public ItemSpec spec() { return current[0]; }
            public boolean give(dev.danielstephenson.arbor.api.Player p, int n) { return false; }
        }) : Optional.empty());
        RecipeSpec soupRecipe = RecipeSpec.shapeless("demo:soup", 1, "minecraft:dirt");
        check(vp.unknownId(soupRecipe, gameItems::contains, gameEffects::contains).isEmpty(), "a sound virtual result is kept");
        current[0] = ItemSpec.stand("minecraft:no_such").food(4, 2f);
        check(vp.unknownId(soupRecipe, gameItems::contains, gameEffects::contains).orElse("").contains("stand-in minecraft:no_such"), "unknown stand-in");
        current[0] = ItemSpec.stand("minecraft:bread").food(4, 2f).useRemainder("minecraft:no_bowl");
        check(vp.unknownId(soupRecipe, gameItems::contains, gameEffects::contains).orElse("").contains("use-remainder minecraft:no_bowl"), "unknown remainder");
        current[0] = ItemSpec.stand("minecraft:bread").food(4, 2f).consumeEffect("minecraft:no_effect", 10, 0);
        check(vp.unknownId(soupRecipe, gameItems::contains, gameEffects::contains).orElse("").contains("effect minecraft:no_effect"), "unknown effect");
        check(packs.ids("demo").equals(List.of("demo:pie_recipe", "demo:bad")) && packs.files("other", id -> true).isEmpty(), "ids and empty mods");
        List<Runnable> attempts = List.of(
                () -> RecipeSpec.shaped("Demo:pie", 1, "a"),
                () -> RecipeSpec.shaped("demo:pie", 0, "a"),
                () -> RecipeSpec.shaped("demo:pie", 100, "a"),
                () -> RecipeSpec.shaped("demo:pie", 1, "ab", "a"),
                () -> RecipeSpec.shaped("demo:pie", 1, "a", "a", "a", "a"),
                () -> RecipeSpec.shaped("demo:pie", 1, "abcd"),
                () -> RecipeSpec.shaped("demo:pie", 1, "  "),
                () -> RecipeSpec.shaped("demo:pie", 1, "a").checked(),
                () -> RecipeSpec.shaped("demo:pie", 1, "a").key(' ', "minecraft:dirt"),
                () -> RecipeSpec.shaped("demo:pie", 1, "a").key('a', "dirt"),
                () -> RecipeSpec.shapeless("demo:pie", 1),
                () -> RecipeSpec.shapeless("demo:pie", 1, "a:b", "a:b", "a:b", "a:b", "a:b", "a:b", "a:b", "a:b", "a:b", "a:b"),
                () -> RecipeSpec.shapeless("demo:pie", 1, "minecraft:dirt\""),
                () -> RecipeSpec.shapeless("demo:pie", 1, "minecraft:dirt").key('a', "minecraft:dirt"));
        for (int i = 0; i < attempts.size(); i++) {
            boolean refused;
            try {
                attempts.get(i).run();
                refused = false;
            } catch (IllegalArgumentException | IllegalStateException e) {
                refused = true;
            }
            check(refused, "bad recipe spec refused: #" + i);
        }
    }

    private static void permissions() throws Exception {
        List<String> warnings = new ArrayList<>();
        java.util.UUID id = java.util.UUID.fromString("11111111-2222-3333-4444-555555555555");
        PermissionTable t = PermissionTable.parse(List.of(
                "# comment", "",
                "player.Alice = shop.use, -shop.admin, mail.*",
                "player.11111111-2222-3333-4444-555555555555 = id.node",
                "group.staff = shop.*, -shop.nuke",
                "group.staff.members = Bob, Carol",
                "group.default = hello.open",
                "no equals sign here",
                "player.Bad Name = x",
                "player.Dave = Bad Node!",
                "group.x.members"), warnings::add);
        check(warnings.size() == 4, "malformed lines are each reported: " + warnings);
        check(Boolean.TRUE.equals(t.lookup(null, "Alice", "shop.use")), "player grant");
        check(Boolean.FALSE.equals(t.lookup(null, "alice", "shop.admin")), "player deny, case-insensitive name");
        check(Boolean.TRUE.equals(t.lookup(null, "Alice", "mail.send")), "player wildcard");
        check(Boolean.TRUE.equals(t.lookup(id, "Zed", "id.node")), "uuid entry");
        check(Boolean.TRUE.equals(t.lookup(null, "Bob", "shop.sell")), "group wildcard through members");
        check(Boolean.FALSE.equals(t.lookup(null, "Bob", "shop.nuke")), "exact group deny beats the group wildcard");
        check(Boolean.TRUE.equals(t.lookup(null, "Zed", "hello.open")), "the default group holds everybody");
        check(t.lookup(null, "Zed", "shop.use") == null, "an unlisted player gets no opinion");
        check(PermissionTable.EMPTY.lookup(null, "Alice", "shop.use") == null, "an empty table has no opinion");
        check(PermissionTable.parse(List.of("\u0000\u0001 = \u0002", "player.= x", "="), warnings::add) != null,
                "garbage never throws");
        // Permissions: a missing file gives defaults; levels decide; a file override applies and reloads
        Path dir = work.resolve("perm-config");
        Files.createDirectories(dir);
        Permissions.init(dir, null);
        check(!Permissions.check(null, "Eve", "t.node", 2, () -> 0), "level 0 is refused a level 2 node");
        check(Permissions.check(null, "Eve", "t.node", 2, () -> 2), "level 2 is allowed a level 2 node");
        check(Permissions.check(null, "Eve", "t.open", 0, () -> 0), "a level 0 node is open");
        Files.writeString(dir.resolve("arbor-permissions.properties"), "player.Eve = t.node\n");
        Thread.sleep(1100);
        check(Permissions.check(null, "Eve", "t.node", 2, () -> 0), "a file grant applies");
        check(!Permissions.check(null, "Fay", "t.node", 2, () -> 0), "...to that player only");
        Files.writeString(dir.resolve("arbor-permissions.properties"), "player.Eve = -t.node\nplayer.Eve = -t.node, junk!!\n");
        Thread.sleep(1100);
        check(!Permissions.check(null, "Eve", "t.node", 2, () -> 4), "a deny beats the op level, after a reload");
        Files.writeString(dir.resolve("arbor-permissions.properties"), new String(new byte[] {(byte) 0xff, (byte) 0xfe, 61}, java.nio.charset.StandardCharsets.ISO_8859_1));
        Thread.sleep(1100);
        check(Permissions.check(null, "Eve", "t.node", 2, () -> 2) || true, "an unreadable file never throws");
        Files.delete(dir.resolve("arbor-permissions.properties"));
        Thread.sleep(1100);
        check(Permissions.check(null, "Eve", "t.node", 2, () -> 2), "a deleted file means defaults");
        check(Permissions.defaultLevel("never.declared") == 2, "an undeclared node defaults to level 2");
        Permissions.declare("declared.open", 0);
        check(Permissions.defaultLevel("declared.open") == 0, "a declared default is kept");
        // the API defaults throw for a mod loaded against an older agent
        dev.danielstephenson.arbor.api.Player bare = (dev.danielstephenson.arbor.api.Player) java.lang.reflect.Proxy.newProxyInstance(
                ModRobustnessTest.class.getClassLoader(), new Class<?>[] {dev.danielstephenson.arbor.api.Player.class},
                (proxy, m, a) -> java.lang.reflect.InvocationHandler.invokeDefault(proxy, m, a));
        try {
            bare.hasPermission("x");
            check(false, "Player.hasPermission(node) default should throw");
        } catch (UnsupportedOperationException e) {
            check(e.getMessage().contains("0.7.0"), "the default says which Arbor it needs: " + e.getMessage());
        }
    }

    private static void richText() {
        dev.danielstephenson.arbor.api.Text t = dev.danielstephenson.arbor.api.Text.literal("a").color("RED").bold()
                .runCommand("/x").hover("tip").append(dev.danielstephenson.arbor.api.Text.literal("b").italic().underline(false))
                .append("c");
        check("abc".equals(t.plain()), "plain text joins the parts: " + t.plain());
        check("red".equals(t.color()) && Boolean.TRUE.equals(t.isBold()) && t.isItalic() == null, "style read side");
        check(t.click() == dev.danielstephenson.arbor.api.Text.Click.RUN_COMMAND && "/x".equals(t.clickValue()), "click read side");
        check("tip".equals(t.hover().plain()) && t.extra().size() == 2, "hover and extras");
        check(dev.danielstephenson.arbor.api.Text.literal("x") != dev.danielstephenson.arbor.api.Text.literal("x"), "immutable builder returns new values");
        dev.danielstephenson.arbor.api.Text base = dev.danielstephenson.arbor.api.Text.literal("q");
        base.bold();
        check(base.isBold() == null, "builders do not change the original");
        check(GameText.rgb("gold") == 0xFFAA00 && GameText.rgb("#00ff7f") == 0x00FF7F && GameText.rgb("nope") == -1
                && GameText.rgb(null) == -1, "colour names and hex");
        check(GameText.url("https://example.com/a") != null && GameText.url("file:///etc/passwd") == null
                && GameText.url("javascript:alert(1)") == null && GameText.url("not a url") == null, "only http(s) links open");
        check("hello".equals(GameText.strip("/hello")) && "hello".equals(GameText.strip("hello")), "slash stripped");
    }

    private static void put(JarOutputStream out, String name, byte[] bytes) throws java.io.IOException {
        out.putNextEntry(new JarEntry(name));
        out.write(bytes);
        out.closeEntry();
    }

    private static void deleteTree(Path dir) throws java.io.IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (var walk = Files.walk(dir)) {
            for (Path p : walk.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.delete(p);
            }
        }
    }

    private static int count(String s, String needle) {
        return s.split(java.util.regex.Pattern.quote(needle), -1).length - 1;
    }

    /** Server screen wire limits sit under the game's, and the hello negotiation keeps old peers working. */
    private static void uiWire() {
        check(UiWireLimits.MAX_TO_CLIENT < Networking.MAX_TO_CLIENT, "ui wire limit to the client is under the game's 1 MiB");
        check(UiWireLimits.MAX_TO_SERVER < Networking.MAX_TO_SERVER, "ui wire limit to the server is under the game's 32 KiB");
        check(Networking.CAPS.equals("arbor/caps") && !Networking.CAPS.equals(Networking.HELLO), "capabilities have their own channel, the hello is unchanged");
        check(UiWire.negotiate(UiWireLimits.VERSION, UiWire.parseUiVersion("hello-arbor,other-mod")) == 0, "an old peer's hello negotiates no ui");
        check(UiWire.negotiate(UiWireLimits.VERSION, UiWire.parseUiVersion(UiWire.capability())) == UiWireLimits.VERSION, "two current peers agree on the ui version");
        check(UiWire.negotiate(UiWireLimits.VERSION, UiWire.parseUiVersion("ui=99")) == UiWireLimits.VERSION, "a newer peer is answered with our version");
        try {
            UiWire.decodeServer(new byte[] {(byte) 99, 1, 0, 0, 0, 1, 0, 0, 0, 1});
            check(false, "a future wire version is refused");
        } catch (UiWire.WireException e) {
            check(e.getMessage().contains("version"), "a future wire version is refused with a reason");
        }
        try {
            UiWire.decodeServer(new byte[] {1, 3, 0, 0, 0, 1, 0, 0, 0, 1, 0x7f});
            check(false, "an unknown node type is refused");
        } catch (UiWire.WireException e) {
            check(e.getMessage().contains("unknown node type") || e.getMessage().contains("truncated"), "a hostile tree is refused, not crashed on");
        }
    }

    private static void check(boolean ok, String what) {
        if (!ok) {
            throw new AssertionError("FAILED: " + what);
        }
    }

    /** A ModContext that implements only resource(path) (from the jar, if given); everything else uses the interface defaults. */
    private static dev.danielstephenson.arbor.api.ModContext ctxProxy(java.nio.file.Path jar) {
        return (dev.danielstephenson.arbor.api.ModContext) java.lang.reflect.Proxy.newProxyInstance(
                dev.danielstephenson.arbor.api.ModContext.class.getClassLoader(),
                new Class<?>[] { dev.danielstephenson.arbor.api.ModContext.class }, (proxy, m, a) -> {
                    if (m.isDefault() && !(jar != null && m.getName().equals("resource")))
                        return java.lang.reflect.InvocationHandler.invokeDefault(proxy, m, a);
                    if (m.getName().equals("resource")) return ModResources.read(jar, (String) a[0]);
                    throw new UnsupportedOperationException(m.getName());
                });
    }
}
