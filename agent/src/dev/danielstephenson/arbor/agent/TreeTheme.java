package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The tree theme (docs/theme.md): a built-in client resource pack that ships inside the agent jar, and the one
 * setting that turns the whole theme off. The setting is {@code theme=true|false} in {@code config/arbor.properties}
 * (default true); Arbor writes that file, never the player's {@code options.txt}.
 *
 * <p>The pack is a {@code RepositorySource} added to the client's {@code PackRepository} when its constructor
 * returns (hook {@code pack_repository_built}). Its pack is required and fixed on top, so the game's own
 * {@code rebuildSelected} selects it every time the repository is reloaded, whatever options.txt lists, and the
 * Resource Packs screen shows it locked. While the theme is off the source offers no pack: the pack drops out
 * of the available and selected lists and the game is vanilla again. {@link #reload} applies a change at once.
 */
final class TreeTheme {
    static final String PACK_ID = "arbor_theme";
    private static final String PACK_DIR = "arbor-theme-pack";
    private static final String KEY = "theme";
    private static final TreeTheme SHARED = new TreeTheme();

    private volatile boolean enabled;
    private volatile Path file;
    private volatile Object pack;

    static TreeTheme shared() {
        return SHARED;
    }

    /** Reads {@code <config dir>/arbor.properties}; the theme is on unless it says {@code theme=false}. */
    void init(Path configDir) {
        file = configDir.resolve("arbor.properties");
        Properties p = load();
        String v = p == null ? "true" : p.getProperty(KEY, "true").trim();
        enabled = !v.equalsIgnoreCase("false");
        ModLoader.log("tree theme: " + (enabled ? "on" : "off") + " (" + file + ")");
    }

    boolean enabled() {
        return enabled;
    }

    /** Turns the theme on or off and writes the file (other keys in it are kept). */
    void setEnabled(boolean on) {
        enabled = on;
        Path f = file;
        if (f == null) {
            return;
        }
        Properties p = load();
        if (p == null) {
            // Writing now would replace the file with only this key and lose the other settings in it.
            ModLoader.log("tree theme: switched " + (on ? "on" : "off") + " for this session only; " + f + " could not be read, so it was not written");
            return;
        }
        p.setProperty(KEY, Boolean.toString(on));
        try {
            Path dir = f.toAbsolutePath().getParent();
            Files.createDirectories(dir);
            // A temp file and a move, so a crash mid-write never leaves a truncated settings file.
            Path tmp = Files.createTempFile(dir, f.getFileName().toString(), ".tmp");
            try {
                try (Writer w = Files.newBufferedWriter(tmp, StandardCharsets.UTF_8)) {
                    p.store(w, "Arbor client settings. theme=false switches the tree theme off.");
                }
                try {
                    Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                    Files.move(tmp, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(tmp);
            }
        } catch (IOException e) {
            ModLoader.log("tree theme: could not write " + f + ": " + e);
        }
        ModLoader.log("tree theme: switched " + (on ? "on" : "off"));
    }

    /** The file's settings (empty when there is no file), or null when it exists but could not be read. */
    private Properties load() {
        Properties p = new Properties();
        Path f = file;
        if (f != null && Files.isRegularFile(f)) {
            try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                p.load(r);
            } catch (IOException | IllegalArgumentException e) {
                ModLoader.log("tree theme: could not read " + f + ": " + e);
                return null;
            }
        }
        return p;
    }

    /**
     * Hook {@code pack_repository_built}: the game's resource pack repository was just constructed. Only the client's
     * (its sources include a class from {@code net.minecraft.client}) gets the theme source; the repositories of
     * the integrated server's world and data packs do not.
     */
    @SuppressWarnings("unchecked")
    void repositoryBuilt(Object repository) {
        try {
            Field sources = repository.getClass().getDeclaredField("sources");
            sources.setAccessible(true);
            Set<Object> old = (Set<Object>) sources.get(repository);
            if (old.stream().noneMatch(s -> s.getClass().getName().startsWith("net.minecraft.client."))) {
                return;
            }
            ClassLoader game = repository.getClass().getClassLoader();
            Class<?> sourceType = Class.forName("net.minecraft.server.packs.repository.RepositorySource", false, game);
            Object source = Proxy.newProxyInstance(game, new Class<?>[] {sourceType}, (proxy, method, args) -> {
                switch (method.getName()) {
                    case "loadPacks" -> offer(game, (Consumer<Object>) args[0]);
                    case "hashCode" -> { return System.identityHashCode(proxy); }
                    case "equals" -> { return proxy == args[0]; }
                    case "toString" -> { return "ArborThemeSource"; }
                    default -> { }
                }
                return null;
            });
            Set<Object> merged = new LinkedHashSet<>(old);
            merged.add(source);
            sources.set(repository, java.util.Collections.unmodifiableSet(merged));
            ModLoader.log("tree theme: pack source added to the client pack repository (" + old.size() + " other source(s))");
        } catch (ReflectiveOperationException | RuntimeException e) {
            ModLoader.log("tree theme: could not add the pack source, the theme stays off: " + e);
        }
    }

    /** {@code RepositorySource.loadPacks}: hands over the theme pack while the theme is on. */
    private void offer(ClassLoader game, Consumer<Object> out) {
        if (!enabled) {
            return;
        }
        try {
            Object p = pack;
            if (p == null) {
                p = pack = createPack(game);
            }
            out.accept(p);
        } catch (ReflectiveOperationException | IOException | RuntimeException e) {
            ModLoader.log("tree theme: could not build the pack: " + e);
        }
    }

    /** {@code Pack.readMetaAndCreate(info, supplier, CLIENT_RESOURCES, required + fixed + TOP)} over the jar's pack folder. */
    private static Object createPack(ClassLoader game) throws ReflectiveOperationException, IOException {
        Path root = packRoot();
        Class<?> infoType = Class.forName("net.minecraft.server.packs.PackLocationInfo", false, game);
        Class<?> componentType = Class.forName("net.minecraft.network.chat.Component", false, game);
        Class<?> sourceType = Class.forName("net.minecraft.server.packs.repository.PackSource", false, game);
        Class<?> packType = Class.forName("net.minecraft.server.packs.repository.Pack", false, game);
        Class<?> position = Class.forName("net.minecraft.server.packs.repository.Pack$Position", false, game);
        Class<?> typeEnum = Class.forName("net.minecraft.server.packs.PackType", false, game);
        Class<?> configType = Class.forName("net.minecraft.server.packs.PackSelectionConfig", false, game);
        Class<?> resourcesType = Class.forName("net.minecraft.server.packs.PathPackResources", false, game);
        Class<?> supplierType = Class.forName("net.minecraft.server.packs.repository.Pack$ResourcesSupplier", false, game);

        Object title = Reflect.call(componentType, "literal", "Arbor tree theme");
        Object builtIn = sourceType.getField("BUILT_IN").get(null);
        Object info = Reflect.create(infoType, PACK_ID, title, builtIn, Optional.empty());
        Object supplier = Proxy.newProxyInstance(game, new Class<?>[] {supplierType}, (proxy, method, args) -> {
            switch (method.getName()) {
                case "openMetadata" -> { return Reflect.create(resourcesType, args[0], root); }
                case "openResources" -> { return Stream.of(Reflect.create(resourcesType, args[0], root)); }
                case "hashCode" -> { return System.identityHashCode(proxy); }
                case "equals" -> { return proxy == args[0]; }
                case "toString" -> { return "ArborThemeResources"; }
                default -> { return null; }
            }
        });
        Object top = position.getField("TOP").get(null);
        Object config = Reflect.create(configType, true, top, true);
        Object clientResources = typeEnum.getField("CLIENT_RESOURCES").get(null);
        Object made = Reflect.call(packType, "readMetaAndCreate", info, supplier, clientResources, config);
        if (made == null) {
            throw new IllegalStateException("the game rejected the pack metadata (pack.mcmeta)");
        }
        return made;
    }

    /** The {@code arbor-theme-pack} folder inside the agent jar (or beside the classes when run from a folder). */
    private static Path packRoot() throws IOException {
        java.net.URL url = ArborAgent.class.getResource("/" + PACK_DIR + "/pack.mcmeta");
        if (url == null) {
            throw new IOException(PACK_DIR + "/pack.mcmeta is missing from the agent");
        }
        try {
            URI uri = url.toURI();
            if ("jar".equals(uri.getScheme())) {
                try {
                    FileSystems.newFileSystem(uri, Map.of());
                } catch (FileSystemAlreadyExistsException ignored) {
                    // opened by an earlier call; stays open for the life of the game
                }
            }
            return Paths.get(uri).getParent();
        } catch (java.net.URISyntaxException e) {
            throw new IOException(e);
        }
    }

    /**
     * Applies a changed setting without a restart: {@code PackRepository.reload()} (the source now offers the pack,
     * or not), then {@code Minecraft.reloadResourcePacks()}. Runs on the client thread.
     */
    void reload(Object minecraft) {
        try {
            Object repository = Reflect.call(minecraft, "getResourcePackRepository");
            Reflect.call(repository, "reload");
            Reflect.call(minecraft, "reloadResourcePacks");
            ModLoader.log("tree theme: resources reloading (theme " + (enabled ? "on" : "off") + ")");
        } catch (ReflectiveOperationException | RuntimeException e) {
            Throwable t = e instanceof InvocationTargetException ite ? ite.getCause() : e;
            ModLoader.log("tree theme: could not reload the resources, applies on restart: " + t);
        }
    }
}
