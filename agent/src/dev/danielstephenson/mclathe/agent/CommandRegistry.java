package dev.danielstephenson.mclathe.agent;

import dev.danielstephenson.mclathe.api.ArgType;
import dev.danielstephenson.mclathe.api.CommandArgs;
import dev.danielstephenson.mclathe.api.CommandBuilder;
import dev.danielstephenson.mclathe.api.CommandHandler;
import dev.danielstephenson.mclathe.api.CommandSender;
import dev.danielstephenson.mclathe.api.Commands;
import dev.danielstephenson.mclathe.api.Player;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Holds mod commands and adds them to each new game command tree ({@code COMMANDS_CREATED}: the end
 * of the {@code net.minecraft.commands.Commands} constructor, at server start and on /reload).
 *
 * <p>The tree is the game's bundled Brigadier library (Mojang's, shipped inside the server jar). It
 * is reached by reflection through the game's own class loader, so the agent has no compile-time
 * dependency on it. Names used (all read with javap; docs/hooks.md lists them): Brigadier's
 * {@code LiteralArgumentBuilder.literal}, {@code ArgumentBuilder.executes/then/requires},
 * {@code CommandDispatcher.register}, {@code Command.run}, {@code CommandContext.getSource/getArgument},
 * {@code StringArgumentType.word/greedyString}, {@code IntegerArgumentType.integer}; the game's
 * {@code Commands.getDispatcher/argument/hasPermission/LEVEL_*}, {@code EntityArgument.player/getPlayer},
 * {@code CommandSourceStack.getTextName/sendSystemMessage}, {@code Component.literal}.
 * Any failure is logged and the game's tree is left as it was.
 */
final class CommandRegistry {
    private static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    /** {@code net.minecraft.commands.Commands} permission checks, by operator level 0..4. */
    private static final String[] LEVELS = {"LEVEL_ALL", "LEVEL_MODERATORS", "LEVEL_GAMEMASTERS", "LEVEL_ADMINS", "LEVEL_OWNERS"};

    record Arg(String name, ArgType type, boolean optional) {}

    private record Entry(String modId, int permission, List<Arg> args, CommandHandler handler) {
        /** Number of leading nodes (literal + required args) before the command can run. */
        int required() {
            return (int) args.stream().filter(a -> !a.optional()).count();
        }
    }

    private final Map<String, Entry> commands = new ConcurrentHashMap<>();

    Commands forMod(String modId) {
        return new Commands() {
            @Override public void register(String name, CommandHandler handler) {
                add(modId, name, new Entry(modId, 0, List.of(), handler));
            }

            @Override public CommandBuilder command(String name) {
                return builder(modId, name);
            }
        };
    }

    private CommandBuilder builder(String modId, String name) {
        List<Arg> args = new ArrayList<>();
        int[] permission = {0};
        return new CommandBuilder() {
            @Override public CommandBuilder permission(int level) {
                permission[0] = level;
                return this;
            }

            @Override public CommandBuilder argument(String argName, ArgType type) {
                args.add(new Arg(argName, type, false));
                return this;
            }

            @Override public CommandBuilder optionalArgument(String argName, ArgType type) {
                args.add(new Arg(argName, type, true));
                return this;
            }

            @Override public void executes(CommandHandler handler) {
                String problem = validate(permission[0], args);
                if (problem != null) {
                    ModLoader.log("mod " + modId + ": command /" + name + " " + problem + ", ignored");
                } else {
                    add(modId, name, new Entry(modId, permission[0], List.copyOf(args), handler));
                }
            }
        };
    }

    private static String validate(int permission, List<Arg> args) {
        if (permission < 0 || permission >= LEVELS.length) {
            return "has permission level " + permission + " (0-4)";
        }
        boolean seenOptional = false;
        for (int i = 0; i < args.size(); i++) {
            Arg a = args.get(i);
            if (a.name() == null || !NAME.matcher(a.name()).matches() || a.type() == null) {
                return "has an invalid argument " + a.name();
            }
            if (args.stream().filter(o -> a.name().equals(o.name())).count() > 1) {
                return "has argument " + a.name() + " twice";
            }
            if (seenOptional && !a.optional()) {
                return "has required argument " + a.name() + " after an optional one";
            }
            if (a.type() == ArgType.TEXT && i != args.size() - 1) {
                return "has TEXT argument " + a.name() + " that is not the last";
            }
            seenOptional |= a.optional();
        }
        return null;
    }

    private void add(String modId, String name, Entry entry) {
        if (name == null || !NAME.matcher(name).matches() || entry.handler() == null) {
            ModLoader.log("mod " + modId + ": invalid command name " + name + ", ignored");
        } else if (commands.putIfAbsent(name, entry) != null) {
            ModLoader.log("mod " + modId + ": command /" + name + " already registered by "
                    + commands.get(name).modId() + ", ignored");
        }
    }

    /** Called with the game's Commands object; adds every registered command to its dispatcher. */
    void install(Object gameCommands) {
        if (commands.isEmpty()) {
            return;
        }
        try {
            Brigadier g = new Brigadier(gameCommands.getClass().getClassLoader());
            Object dispatcher = gameCommands.getClass().getMethod("getDispatcher").invoke(gameCommands);
            Method register = dispatcher.getClass().getMethod("register", g.literalBuilder);
            for (Map.Entry<String, Entry> e : commands.entrySet()) {
                register.invoke(dispatcher, tree(g, e.getKey(), e.getValue()));
            }
            ModLoader.log("registered " + commands.size() + " command(s): /" + String.join(", /", commands.keySet()));
        } catch (Throwable t) {
            ModLoader.log("could not register commands, game commands unchanged: " + t);
        }
    }

    /**
     * Builds literal -> arg1 -> arg2 ... A node runs the command once all required arguments are
     * in. Brigadier's {@code then} builds the child immediately, so the chain is built from the end.
     */
    private static Object tree(Brigadier g, String name, Entry entry) throws ReflectiveOperationException {
        Object run = g.command(name, entry);
        List<Object> nodes = new ArrayList<>();
        nodes.add(g.literal.invoke(null, name));
        for (Arg a : entry.args()) {
            nodes.add(g.argument.invoke(null, a.name(), g.type(a.type())));
        }
        for (int i = nodes.size() - 1; i >= 0; i--) {
            if (i >= entry.required()) {
                g.executes.invoke(nodes.get(i), run);
            }
            if (i < nodes.size() - 1) {
                g.then.invoke(nodes.get(i), nodes.get(i + 1));
            }
        }
        if (entry.permission() > 0) {
            g.requires.invoke(nodes.get(0), g.permission(entry.permission()));
        }
        return nodes.get(0);
    }

    /** Reflection handles into Brigadier and the game's command classes, through the game's loader. */
    private static final class Brigadier {
        final ClassLoader game;
        final Class<?> literalBuilder;
        final Class<?> commandType;
        final Method literal;
        final Method argument;
        final Method executes;
        final Method then;
        final Method requires;

        Brigadier(ClassLoader game) throws ReflectiveOperationException {
            this.game = game;
            literalBuilder = cls("com.mojang.brigadier.builder.LiteralArgumentBuilder");
            Class<?> argumentBuilder = cls("com.mojang.brigadier.builder.ArgumentBuilder");
            commandType = cls("com.mojang.brigadier.Command");
            literal = literalBuilder.getMethod("literal", String.class);
            argument = cls("net.minecraft.commands.Commands").getMethod("argument", String.class,
                    cls("com.mojang.brigadier.arguments.ArgumentType"));
            executes = argumentBuilder.getMethod("executes", commandType);
            then = argumentBuilder.getMethod("then", argumentBuilder);
            requires = argumentBuilder.getMethod("requires", Predicate.class);
        }

        Class<?> cls(String name) throws ClassNotFoundException {
            return Class.forName(name, false, game);
        }

        Object type(ArgType type) throws ReflectiveOperationException {
            return switch (type) {
                case WORD -> cls("com.mojang.brigadier.arguments.StringArgumentType").getMethod("word").invoke(null);
                case TEXT -> cls("com.mojang.brigadier.arguments.StringArgumentType").getMethod("greedyString").invoke(null);
                case INTEGER -> cls("com.mojang.brigadier.arguments.IntegerArgumentType").getMethod("integer").invoke(null);
                case PLAYER -> cls("net.minecraft.commands.arguments.EntityArgument").getMethod("player").invoke(null);
            };
        }

        /** {@code Commands.hasPermission(Commands.LEVEL_x)}: the game's own Predicate on the source. */
        Object permission(int level) throws ReflectiveOperationException {
            Class<?> commands = cls("net.minecraft.commands.Commands");
            Object check = commands.getField(LEVELS[level]).get(null);
            Method has = null;
            for (Method m : commands.getMethods()) {
                if (m.getName().equals("hasPermission") && m.getParameterCount() == 1) {
                    has = m;
                }
            }
            if (has == null) {
                throw new NoSuchMethodException("Commands.hasPermission");
            }
            return has.invoke(null, check);
        }

        /** A Brigadier {@code Command}: reads the arguments, then runs the mod's handler. */
        Object command(String name, Entry entry) {
            return Proxy.newProxyInstance(game, new Class<?>[] {commandType},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "run" -> {
                            Object source = Facades.call(args[0], "getSource");
                            yield run(name, entry, source, arguments(args[0], entry));
                        }
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "toString" -> "mc-lathe command /" + name;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        /**
         * Resolves each argument present in the Brigadier context. A player that cannot be found
         * throws the game's own CommandSyntaxException, which Command.run declares, so the player
         * sees the game's usual error ("No player was found").
         */
        Map<String, Object> arguments(Object context, Entry entry) throws Throwable {
            Map<String, Object> values = new LinkedHashMap<>();
            Method getArgument = context.getClass().getMethod("getArgument", String.class, Class.class);
            for (Arg a : entry.args()) {
                try {
                    Object v = switch (a.type()) {
                        case WORD, TEXT -> getArgument.invoke(context, a.name(), String.class);
                        case INTEGER -> getArgument.invoke(context, a.name(), Integer.class);
                        case PLAYER -> cls("net.minecraft.commands.arguments.EntityArgument")
                                .getMethod("getPlayer", cls("com.mojang.brigadier.context.CommandContext"), String.class)
                                .invoke(null, context, a.name());
                    };
                    values.put(a.name(), v);
                } catch (InvocationTargetException e) {
                    if (e.getCause() instanceof IllegalArgumentException && a.optional()) {
                        continue; // Brigadier: "No such argument", an optional one not given
                    }
                    throw e.getCause();
                }
            }
            return values;
        }
    }

    /** Runs a registered command for a game command source with already resolved arguments (tests). */
    int execute(String name, Object source, Map<String, Object> args) {
        Entry entry = commands.get(name);
        return entry == null ? 0 : run(name, entry, source, args);
    }

    /** Brigadier's Command.run: returns 1 on success, 0 on failure (never throws into the game). */
    private static int run(String name, Entry entry, Object source, Map<String, Object> args) {
        CommandSender sender = sender(source, args);
        try {
            entry.handler().run(sender);
            return 1;
        } catch (Throwable t) {
            System.err.println("[mc-lathe] mod " + entry.modId() + " failed in /" + name + ": " + t);
            sender.reply("/" + name + " failed: " + t.getClass().getSimpleName());
            return 0;
        }
    }

    static CommandSender sender(Object source, Map<String, Object> values) {
        CommandArgs args = new CommandArgs() {
            @Override public boolean has(String n) { return values.containsKey(n); }
            @Override public String string(String n) { return (String) get(n); }
            @Override public int integer(String n) { return (Integer) get(n); }
            @Override public Player player(String n) { return Facades.player(get(n)); }

            private Object get(String n) {
                Object v = values.get(n);
                if (v == null) {
                    throw new IllegalArgumentException("no argument " + n);
                }
                return v;
            }
        };
        return new CommandSender() {
            @Override public String name() {
                Object n = Facades.call(source, "getTextName");
                return n == null ? "?" : n.toString();
            }

            @Override public void reply(String message) {
                try {
                    ClassLoader game = source.getClass().getClassLoader();
                    Class<?> component = Class.forName("net.minecraft.network.chat.Component", false, game);
                    Object text = component.getMethod("literal", String.class).invoke(null, message);
                    source.getClass().getMethod("sendSystemMessage", component).invoke(source, text);
                } catch (ReflectiveOperationException | RuntimeException e) {
                    System.out.println("[mc-lathe] (reply to " + name() + ") " + message);
                }
            }

            @Override public CommandArgs args() { return args; }

            /** {@code CommandSourceStack.getPlayer()}: null for the console and command blocks. */
            @Override public java.util.Optional<Player> player() {
                return java.util.Optional.ofNullable(Facades.player(Facades.call(source, "getPlayer")));
            }

            @Override public boolean hasPermission(int level) {
                return level <= 0 || GameAccess.permissionLevel(source) >= level;
            }

            @Override public Object handle() { return source; }
        };
    }
}
