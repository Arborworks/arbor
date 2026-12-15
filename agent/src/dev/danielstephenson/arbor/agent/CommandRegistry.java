package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.ArgType;
import dev.danielstephenson.arbor.api.Choice;
import dev.danielstephenson.arbor.api.CommandArgs;
import dev.danielstephenson.arbor.api.CommandBuilder;
import dev.danielstephenson.arbor.api.CommandHandler;
import dev.danielstephenson.arbor.api.CommandSender;
import dev.danielstephenson.arbor.api.Commands;
import dev.danielstephenson.arbor.api.Player;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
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
    private static final Pattern CHOICE = Pattern.compile("[A-Za-z0-9_.+-]{1,32}");
    /** {@code net.minecraft.commands.Commands} permission checks, by operator level 0..4. */
    private static final String[] LEVELS = {"LEVEL_ALL", "LEVEL_MODERATORS", "LEVEL_GAMEMASTERS", "LEVEL_ADMINS", "LEVEL_OWNERS"};

    /** {@code choices} is null unless the argument is a {@link Choice} (then its type is WORD). */
    record Arg(String name, ArgType type, boolean optional, List<String> choices, dev.danielstephenson.arbor.api.SuggestionProvider provider) {
        Arg(String name, ArgType type, boolean optional, List<String> choices) {
            this(name, type, optional, choices, null);
        }

        Arg withProvider(dev.danielstephenson.arbor.api.SuggestionProvider p) {
            return new Arg(name, type, optional, choices, p);
        }
    }

    /** One command or subcommand: arguments or literal children, a handler, a permission level. */
    private static final class Node {
        int permission;
        String permissionNode;
        int nodeLevel = 2;
        final List<Arg> args = new ArrayList<>();
        final Map<String, Node> children = new LinkedHashMap<>();
        CommandHandler handler;
        String problem;

        /** Number of argument nodes needed before the command can run. */
        int required() {
            return (int) args.stream().filter(a -> !a.optional()).count();
        }
    }

    private record Entry(String modId, Node root) {}

    private record Alias(String modId, String alias, String target) {}

    private final Map<String, Entry> commands = new ConcurrentHashMap<>();
    private final List<Alias> aliases = new java.util.concurrent.CopyOnWriteArrayList<>();

    Commands forMod(String modId) {
        return new Commands() {
            @Override public void register(String name, CommandHandler handler) {
                Node node = new Node();
                node.handler = handler;
                add(modId, name, node);
            }

            @Override public CommandBuilder command(String name) {
                return new Builder(modId, name, new Node(), true, new ArrayList<>());
            }

            @Override public void alias(String alias, String target) {
                addAlias(modId, alias, target);
            }
        };
    }

    private final class Builder implements CommandBuilder {
        private final String modId;
        private final String name;
        private final Node node;
        private final boolean top;
        private final List<String> aliasNames;

        Builder(String modId, String name, Node node, boolean top, List<String> aliasNames) {
            this.modId = modId;
            this.name = name;
            this.node = node;
            this.top = top;
            this.aliasNames = aliasNames;
        }

        private Builder fail(String problem) {
            if (node.problem == null) {
                node.problem = problem;
            }
            return this;
        }

        @Override public CommandBuilder permission(int level) {
            node.permission = level;
            return this;
        }

        @Override public CommandBuilder permission(String permissionNode, int defaultLevel) {
            if (permissionNode == null || !permissionNode.matches("[a-z0-9_.-]+")) {
                return fail("has permission node '" + permissionNode + "' (lowercase letters, digits, _ . - only)");
            }
            if (defaultLevel < 0 || defaultLevel >= LEVELS.length) {
                return fail("has permission default level " + defaultLevel + " (0-4)");
            }
            node.permissionNode = permissionNode;
            node.nodeLevel = defaultLevel;
            Permissions.declare(permissionNode, defaultLevel);
            return this;
        }

        @Override public CommandBuilder argument(String argName, ArgType type) {
            node.args.add(new Arg(argName, type, false, null));
            return this;
        }

        @Override public CommandBuilder optionalArgument(String argName, ArgType type) {
            node.args.add(new Arg(argName, type, true, null));
            return this;
        }

        @Override public CommandBuilder suggests(dev.danielstephenson.arbor.api.SuggestionProvider provider) {
            if (provider == null) {
                return fail("has suggests(null)");
            }
            if (node.args.isEmpty()) {
                return fail("calls suggests before any argument");
            }
            int last = node.args.size() - 1;
            Arg a = node.args.get(last);
            if (a.provider() != null) {
                return fail("has two suggests on argument " + a.name());
            }
            if (a.choices() != null || a.type() == ArgType.PLAYER) {
                return fail("has suggests on argument " + a.name() + ", which already has its own completion");
            }
            node.args.set(last, a.withProvider(provider));
            return this;
        }

        @Override public CommandBuilder argument(String argName, Choice choice) {
            node.args.add(new Arg(argName, ArgType.WORD, false, choiceValues(choice)));
            return this;
        }

        @Override public CommandBuilder optionalArgument(String argName, Choice choice) {
            node.args.add(new Arg(argName, ArgType.WORD, true, choiceValues(choice)));
            return this;
        }

        private static List<String> choiceValues(Choice choice) {
            return choice == null ? List.of() : choice.values();
        }

        @Override public CommandBuilder literal(String literal, Consumer<CommandBuilder> configure) {
            if (literal == null || !NAME.matcher(literal).matches()) {
                return fail("has an invalid subcommand name " + literal);
            }
            Node child = new Node();
            if (node.children.putIfAbsent(literal, child) != null) {
                return fail("has subcommand " + literal + " twice");
            }
            try {
                configure.accept(new Builder(modId, name + " " + literal, child, false, aliasNames));
            } catch (RuntimeException e) {
                return fail("subcommand " + literal + " failed to build: " + e);
            }
            return this;
        }

        @Override public CommandBuilder alias(String... names) {
            if (!top) {
                return fail("has an alias on a subcommand (aliases are for top-level commands)");
            }
            if (names != null) {
                aliasNames.addAll(java.util.Arrays.asList(names));
            }
            return this;
        }

        @Override public void register() {
            executes(null);
        }

        @Override public void executes(CommandHandler handler) {
            node.handler = handler;
            if (!top) {
                return; // a subcommand: the top-level command registers the whole tree
            }
            if (add(modId, name, node)) {
                for (String a : aliasNames) {
                    addAlias(modId, a, name);
                }
            }
        }
    }

    /** Null when fine, else what is wrong with this command or subcommand (recursively). */
    private static String validate(Node node) {
        if (node.problem != null) {
            return node.problem;
        }
        if (node.permission < 0 || node.permission >= LEVELS.length) {
            return "has permission level " + node.permission + " (0-4)";
        }
        if (!node.args.isEmpty() && !node.children.isEmpty()) {
            return "has both arguments and subcommands";
        }
        if (node.handler == null && node.children.isEmpty()) {
            return node.args.isEmpty() ? "does nothing (no handler and no subcommands)" : "has no handler";
        }
        boolean seenOptional = false;
        for (int i = 0; i < node.args.size(); i++) {
            Arg a = node.args.get(i);
            if (a.name() == null || !NAME.matcher(a.name()).matches() || a.type() == null) {
                return "has an invalid argument " + a.name();
            }
            if (node.args.stream().filter(o -> a.name().equals(o.name())).count() > 1) {
                return "has argument " + a.name() + " twice";
            }
            if (seenOptional && !a.optional()) {
                return "has required argument " + a.name() + " after an optional one";
            }
            if (a.type() == ArgType.TEXT && i != node.args.size() - 1) {
                return "has TEXT argument " + a.name() + " that is not the last";
            }
            if (a.choices() != null && (a.choices().isEmpty() || !a.choices().stream()
                    .allMatch(c -> c != null && CHOICE.matcher(c).matches()))) {
                return "has choice argument " + a.name() + " with no values or an invalid value";
            }
            seenOptional |= a.optional();
        }
        for (Map.Entry<String, Node> c : node.children.entrySet()) {
            String problem = validate(c.getValue());
            if (problem != null) {
                return "subcommand " + c.getKey() + " " + problem;
            }
        }
        return null;
    }

    private boolean add(String modId, String name, Node node) {
        String problem = validate(node);
        if (name == null || !NAME.matcher(name).matches()) {
            ModLoader.log("mod " + modId + ": invalid command name " + name + ", ignored");
        } else if (problem != null) {
            ModLoader.log("mod " + modId + ": command /" + name + " " + problem + ", ignored");
        } else if (commands.containsKey(name) || aliases.stream().anyMatch(a -> a.alias().equals(name))) {
            ModLoader.log("mod " + modId + ": command /" + name + " already registered, ignored");
        } else {
            commands.put(name, new Entry(modId, node));
            return true;
        }
        return false;
    }

    private void addAlias(String modId, String alias, String target) {
        if (alias == null || !NAME.matcher(alias).matches() || target == null) {
            ModLoader.log("mod " + modId + ": invalid command alias " + alias + ", ignored");
        } else if (commands.containsKey(alias) || aliases.stream().anyMatch(a -> a.alias().equals(alias))) {
            ModLoader.log("mod " + modId + ": alias /" + alias + " already registered, ignored");
        } else {
            aliases.add(new Alias(modId, alias, target));
        }
    }

    /** Called with the game's Commands object; adds every registered command to its dispatcher. */
    void install(Object gameCommands) {
        ModLoader.log("commands_created: " + (gameCommands == null ? "null" : gameCommands.getClass().getName())
                + ", " + commands.size() + " command(s) held");
        if (commands.isEmpty() && aliases.isEmpty()) {
            return;
        }
        try {
            Brigadier g = new Brigadier(gameCommands.getClass().getClassLoader());
            // 26.3: the game's Commands object (getDispatcher()); 26.4: the CommandDispatcher itself (Commands keeps none)
            Object dispatcher = gameCommands.getClass().getSimpleName().equals("CommandDispatcher") ? gameCommands
                    : gameCommands.getClass().getMethod("getDispatcher").invoke(gameCommands);
            Method register = dispatcher.getClass().getMethod("register", g.literalBuilder);
            Map<String, Object> registered = new LinkedHashMap<>(); // name -> the dispatcher's LiteralCommandNode
            for (Map.Entry<String, Entry> e : commands.entrySet()) {
                registered.put(e.getKey(), register.invoke(dispatcher, tree(g, e.getKey(), e.getValue())));
            }
            int aliased = 0;
            Object root = dispatcher.getClass().getMethod("getRoot").invoke(dispatcher);
            for (Alias a : aliases) {
                if (!registered.containsKey(a.alias()) && g.child.invoke(root, a.alias()) != null) {
                    // A game command of that name: registering would merge into (and change) the game's node.
                    ModLoader.log("mod " + a.modId() + ": alias /" + a.alias() + " is a game command, ignored");
                    continue;
                }
                Object target = registered.get(a.target());
                if (target == null) {
                    target = g.child.invoke(root, a.target()); // a game or other command: alias it too
                }
                if (target == null) {
                    ModLoader.log("mod " + a.modId() + ": alias /" + a.alias() + " of unknown command /" + a.target() + ", ignored");
                    continue;
                }
                register.invoke(dispatcher, aliasTree(g, a.alias(), target));
                aliased++;
            }
            ModLoader.log("registered " + commands.size() + " command(s): /" + String.join(", /", commands.keySet())
                    + (aliased == 0 ? "" : " and " + aliased + " alias(es)"));
        } catch (Throwable t) {
            ModLoader.log("could not register commands, game commands unchanged: " + t);
        }
    }

    /** {@code literal(alias).requires(target's).executes(target's).redirect(target)}. */
    private static Object aliasTree(Brigadier g, String alias, Object target) throws ReflectiveOperationException {
        Object node = g.literal.invoke(null, alias);
        g.requires.invoke(node, g.nodeRequirement.invoke(target));
        Object command = g.nodeCommand.invoke(target);
        if (command != null) {
            g.executes.invoke(node, command);
        }
        g.redirect.invoke(node, target);
        return node;
    }

    /**
     * Builds literal -> (arguments... | literal children). A node runs the command once all required
     * arguments are in. Brigadier's {@code then} builds the child immediately, so each chain is built
     * from the end, and a literal's children are built before it is attached to its parent.
     */
    private static Object tree(Brigadier g, String name, Entry entry) throws ReflectiveOperationException {
        return tree(g, entry.modId(), name, name, entry.root(), null);
    }

    /** {@code inherited}: the nearest enclosing node's permission node (a subcommand is gated by its parent's). */
    private static Object tree(Brigadier g, String modId, String label, String literalName, Node def, Node inherited)
            throws ReflectiveOperationException {
        Node gate = def.permissionNode != null ? def : inherited;
        Object run = def.handler == null ? null : g.command(label, modId, def, g.serializableTree ? gate : null);
        List<Object> nodes = new ArrayList<>();
        nodes.add(g.literal.invoke(null, literalName));
        for (Arg a : def.args) {
            Object arg = g.argument.invoke(null, a.name(), g.type(a.type()));
            if (a.choices() != null) {
                g.suggests.invoke(arg, g.askServer(g.suggestions(a.choices())));
            } else if (a.provider() != null) {
                g.suggests.invoke(arg, g.askServer(g.dynamicSuggestions(label, modId, a.provider())));
            }
            nodes.add(arg);
        }
        for (int i = nodes.size() - 1; i >= 0; i--) {
            if (run != null && i >= def.required()) {
                g.executes.invoke(nodes.get(i), run);
            }
            if (i < nodes.size() - 1) {
                g.then.invoke(nodes.get(i), nodes.get(i + 1));
            }
        }
        for (Map.Entry<String, Node> c : def.children.entrySet()) {
            g.then.invoke(nodes.get(0), tree(g, modId, label + " " + c.getKey(), c.getKey(), c.getValue(), gate));
        }
        if (def.permissionNode != null && g.serializableTree) {
            // 26.4 sends the tree to clients and only accepts checks it can serialize (PermissionProviderCheck),
            // not a custom predicate. The tree shows the command to everyone; the node is enforced when it runs.
            g.requires.invoke(nodes.get(0), g.permission(0));
        } else if (def.permissionNode != null) {
            String permNode = def.permissionNode;
            int permLevel = def.nodeLevel;
            // evaluated live, so a change to config/arbor-permissions.properties applies at the next run
            g.requires.invoke(nodes.get(0), (Predicate<Object>) source -> Permissions.checkSource(source, permNode, permLevel));
        } else if (def.permission > 0) {
            g.requires.invoke(nodes.get(0), g.permission(def.permission));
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
        final Method redirect;
        final Method suggests;
        final Method child;
        final Method nodeRequirement;
        final Method nodeCommand;
        /** 26.4+: the game's own serializable argument and permission types (see {@code argType}). */
        final boolean serializableTree;

        Brigadier(ClassLoader game) throws ReflectiveOperationException {
            this.game = game;
            boolean serializable;
            try {
                Class.forName("net.minecraft.commands.arguments.SerializableArgument", false, game);
                serializable = true;
            } catch (ClassNotFoundException e) {
                serializable = false;
            }
            serializableTree = serializable;
            literalBuilder = cls("com.mojang.brigadier.builder.LiteralArgumentBuilder");
            Class<?> argumentBuilder = cls("com.mojang.brigadier.builder.ArgumentBuilder");
            commandType = cls("com.mojang.brigadier.Command");
            literal = literalBuilder.getMethod("literal", String.class);
            argument = cls("net.minecraft.commands.Commands").getMethod("argument", String.class,
                    cls("com.mojang.brigadier.arguments.ArgumentType"));
            executes = argumentBuilder.getMethod("executes", commandType);
            then = argumentBuilder.getMethod("then", argumentBuilder);
            requires = argumentBuilder.getMethod("requires", Predicate.class);
            Class<?> node = cls("com.mojang.brigadier.tree.CommandNode");
            redirect = argumentBuilder.getMethod("redirect", node);
            child = node.getMethod("getChild", String.class);
            nodeRequirement = node.getMethod("getRequirement");
            nodeCommand = node.getMethod("getCommand");
            suggests = cls("com.mojang.brigadier.builder.RequiredArgumentBuilder")
                    .getMethod("suggests", cls("com.mojang.brigadier.suggestion.SuggestionProvider"));
        }

        Class<?> cls(String name) throws ClassNotFoundException {
            return Class.forName(name, false, game);
        }

        Object type(ArgType type) throws ReflectiveOperationException {
            return switch (type) {
                case WORD -> argType("StringArgument", "StringArgumentType", "word");
                case TEXT -> argType("StringArgument", "StringArgumentType", "greedyString");
                case INTEGER -> argType("IntegerArgument", "IntegerArgumentType", "integer");
                case PLAYER -> cls("net.minecraft.commands.arguments.EntityArgument").getMethod("player").invoke(null);
            };
        }

        /**
         * 26.4 only sends and rebuilds trees of its own serializable argument types, so Brigadier's
         * {@code StringArgumentType}/{@code IntegerArgumentType} are rejected ("Invalid argument type").
         * It has same-named factories on {@code net.minecraft.commands.arguments.StringArgument/IntegerArgument};
         * 26.3 has no such classes and keeps the Brigadier ones.
         */
        private Object argType(String gameClass, String brigadierClass, String factory) throws ReflectiveOperationException {
            try {
                return cls("net.minecraft.commands.arguments." + gameClass).getMethod(factory).invoke(null);
            } catch (ClassNotFoundException | NoSuchMethodException e) {
                return cls("com.mojang.brigadier.arguments." + brigadierClass).getMethod(factory).invoke(null);
            }
        }

        /**
         * 26.4 only accepts suggestion providers it can serialize: {@code CustomSuggestion.BrigadierWrapper}s, whose
         * tree entry is {@code minecraft:ask_server}. A {@code ServerOnlyCustomSuggestion} is serialized as
         * ask_server and its {@code generate(MinecraftServer, CommandContext, SuggestionsBuilder)} runs when the
         * client asks. This wraps {@code inner} (a plain Brigadier provider) in one. On 26.3 it returns
         * {@code inner} unchanged.
         */
        Object askServer(Object inner) throws ReflectiveOperationException {
            if (!serializableTree) {
                return inner;
            }
            Class<?> serverOnly = cls("net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion");
            Method getSuggestions = cls("com.mojang.brigadier.suggestion.SuggestionProvider")
                    .getMethod("getSuggestions", cls("com.mojang.brigadier.context.CommandContext"),
                            cls("com.mojang.brigadier.suggestion.SuggestionsBuilder"));
            Object custom = Proxy.newProxyInstance(game, new Class<?>[] {serverOnly}, (proxy, method, args) -> {
                if (method.getName().equals("generate") && args.length == 3) {
                    try {
                        return getSuggestions.invoke(inner, args[1], args[2]);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                }
                return switch (method.getName()) {
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    case "toString" -> "arbor ask-server " + inner;
                    default -> {
                        if (!method.isDefault()) {
                            throw new UnsupportedOperationException(method.getName());
                        }
                        yield java.lang.reflect.InvocationHandler.invokeDefault(proxy, method, args);
                    }
                };
            });
            return cls("net.minecraft.commands.suggestions.CustomSuggestion").getMethod("toBrigadier").invoke(custom);
        }

        /**
         * The command source behind a suggestion request. 26.3 passes the {@code CommandSourceStack}; 26.4 passes a
         * {@code SuggestionContext}, whose entity (the asking player) makes one.
         */
        Object suggestionSource(Object context) throws ReflectiveOperationException {
            Object source = Facades.call(context, "getSource");
            if (serializableTree && source != null && !source.getClass().getName().endsWith("CommandSourceStack")) {
                Object entity = Facades.call(source, "entity");
                return entity.getClass().getMethod("createCommandSourceStack").invoke(entity);
            }
            return source;
        }

        /**
         * A Brigadier {@code SuggestionProvider} offering the words that start with what was typed. It is
         * not one the game knows by name, so the tree sent to clients says {@code minecraft:ask_server}: the client
         * asks on tab and this answers.
         */
        Object suggestions(List<String> words) throws ReflectiveOperationException {
            Class<?> provider = cls("com.mojang.brigadier.suggestion.SuggestionProvider");
            Class<?> builder = cls("com.mojang.brigadier.suggestion.SuggestionsBuilder");
            Method remaining = builder.getMethod("getRemainingLowerCase");
            Method suggest = builder.getMethod("suggest", String.class);
            Method build = builder.getMethod("buildFuture");
            return Proxy.newProxyInstance(game, new Class<?>[] {provider}, (proxy, method, args) -> switch (method.getName()) {
                case "getSuggestions" -> {
                    String typed = (String) remaining.invoke(args[1]);
                    for (String w : words) {
                        if (w.toLowerCase(java.util.Locale.ROOT).startsWith(typed)) {
                            suggest.invoke(args[1], w);
                        }
                    }
                    yield build.invoke(args[1]);
                }
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "arbor choices " + words;
                default -> throw new UnsupportedOperationException(method.getName());
            });
        }

        /**
         * A Brigadier {@code SuggestionProvider} that asks the mod's provider on each tab press. It runs on the
         * server thread (the game handles suggestion requests there), so it is not run on a thread of its own; a
         * provider that takes over 50 ms is logged once. Exceptions are logged once and mean no suggestions.
         */
        Object dynamicSuggestions(String label, String modId, dev.danielstephenson.arbor.api.SuggestionProvider mod) throws ReflectiveOperationException {
            Class<?> provider = cls("com.mojang.brigadier.suggestion.SuggestionProvider");
            Class<?> builder = cls("com.mojang.brigadier.suggestion.SuggestionsBuilder");
            Method remaining = builder.getMethod("getRemaining");
            Method suggest = builder.getMethod("suggest", String.class);
            Method build = builder.getMethod("buildFuture");
            java.util.concurrent.atomic.AtomicBoolean warned = new java.util.concurrent.atomic.AtomicBoolean();
            return Proxy.newProxyInstance(game, new Class<?>[] {provider}, (proxy, method, args) -> switch (method.getName()) {
                case "getSuggestions" -> {
                    String typed = (String) remaining.invoke(args[1]);
                    long start = System.nanoTime();
                    try {
                        CommandSender sender = sender(suggestionSource(args[0]), Map.of());
                        for (String w : filterSuggestions(mod.suggest(sender, typed), typed)) {
                            suggest.invoke(args[1], w);
                        }
                    } catch (Throwable t) {
                        if (warned.compareAndSet(false, true)) {
                            ModFailures.report(modId, "tab completion of /" + label, t);
                        }
                    }
                    if (System.nanoTime() - start > 50_000_000L && warned.compareAndSet(false, true)) {
                        System.err.println("[arbor] " + modId + ": tab completion of /" + label
                                + " took over 50 ms; it runs on the server thread, keep it fast");
                    }
                    yield build.invoke(args[1]);
                }
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "arbor suggestions of /" + label;
                default -> throw new UnsupportedOperationException(method.getName());
            });
        }

        /** The listed spelling of the word typed (case ignored), or the game's red error naming the choices. */
        String choose(Arg a, String typed) throws Throwable {
            for (String c : a.choices()) {
                if (c.equalsIgnoreCase(typed)) {
                    return c;
                }
            }
            throw syntaxError("Unknown " + a.name() + " '" + typed + "', expected one of: " + String.join(", ", a.choices()));
        }

        /** Brigadier's own "Incorrect argument"-style red error, as the {@code CommandSyntaxException} {@code Command.run} declares. */
        Throwable syntaxError(String message) throws ReflectiveOperationException {
            Object text = cls("com.mojang.brigadier.LiteralMessage").getConstructor(String.class).newInstance(message);
            Object type = cls("com.mojang.brigadier.exceptions.SimpleCommandExceptionType")
                    .getConstructor(cls("com.mojang.brigadier.Message")).newInstance(text);
            return (Throwable) type.getClass().getMethod("create").invoke(type);
        }

        /** {@code Commands.hasPermission(Commands.LEVEL_x)}: the game's own Predicate on the source. */
        Object permission(int level) throws ReflectiveOperationException {
            Class<?> commands = cls("net.minecraft.commands.Commands");
            Object check = GameAccess.levelCheck(commands, level);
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
        Object command(String name, String modId, Node entry, Node gate) {
            return Proxy.newProxyInstance(game, new Class<?>[] {commandType},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "run" -> {
                            Object source = Facades.call(args[0], "getSource");
                            if (gate != null && !Permissions.checkSource(source, gate.permissionNode, gate.nodeLevel)) {
                                CommandSender denied = sender(source, Map.of());
                                denied.reply("You do not have permission to use this command");
                                yield 0;
                            }
                            yield run(name, modId, entry.handler, source, arguments(args[0], entry));
                        }
                        case "hashCode" -> System.identityHashCode(proxy);
                        case "equals" -> proxy == args[0];
                        case "toString" -> "arbor command /" + name;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }

        /**
         * Resolves each argument present in the Brigadier context. A player that cannot be found
         * throws the game's own CommandSyntaxException, which Command.run declares, so the player
         * sees the game's usual error ("No player was found").
         */
        Map<String, Object> arguments(Object context, Node entry) throws Throwable {
            Map<String, Object> values = new LinkedHashMap<>();
            Method getArgument = context.getClass().getMethod("getArgument", String.class, Class.class);
            for (Arg a : entry.args) {
                try {
                    Object v = switch (a.type()) {
                        case WORD, TEXT -> getArgument.invoke(context, a.name(), String.class);
                        case INTEGER -> getArgument.invoke(context, a.name(), Integer.class);
                        case PLAYER -> cls("net.minecraft.commands.arguments.EntityArgument")
                                .getMethod("getPlayer", cls("com.mojang.brigadier.context.CommandContext"), String.class)
                                .invoke(null, context, a.name());
                    };
                    if (a.choices() != null) {
                        v = choose(a, (String) v);
                    }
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

    /** Maximum words one tab press sends. */
    static final int MAX_SUGGESTIONS = 100;

    /** The provider's words that start with what was typed (ignoring case): no blanks, spaces or duplicates, at most 100. */
    static List<String> filterSuggestions(List<String> words, String typed) {
        List<String> out = new ArrayList<>();
        if (words == null) {
            return out;
        }
        String prefix = typed == null ? "" : typed.toLowerCase(java.util.Locale.ROOT);
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (String w : words) {
            if (out.size() >= MAX_SUGGESTIONS) {
                break;
            }
            if (w != null && !w.isBlank() && w.indexOf(' ') < 0 && w.toLowerCase(java.util.Locale.ROOT).startsWith(prefix)
                    && seen.add(w)) {
                out.add(w);
            }
        }
        return out;
    }

    /** Runs a registered command for a game command source with already resolved arguments (tests). */
    int execute(String name, Object source, Map<String, Object> args) {
        Entry entry = commands.get(name);
        return entry == null ? 0 : run(name, entry.modId(), entry.root().handler, source, args);
    }

    /** Brigadier's Command.run: returns 1 on success, 0 on failure (never throws into the game). */
    private static int run(String name, String modId, CommandHandler handler, Object source, Map<String, Object> args) {
        CommandSender sender = sender(source, args);
        try {
            handler.run(sender);
            return 1;
        } catch (Throwable t) {
            ModFailures.report(modId, "command /" + name, t);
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
                    System.out.println("[arbor] (reply to " + name() + ") " + message);
                }
            }

            @Override public void reply(dev.danielstephenson.arbor.api.Text text) {
                try {
                    source.getClass().getMethod("sendSystemMessage", Class.forName("net.minecraft.network.chat.Component", false,
                            source.getClass().getClassLoader())).invoke(source, GameText.component(source, text));
                } catch (ReflectiveOperationException | RuntimeException e) {
                    System.out.println("[arbor] (reply to " + name() + ") " + text.plain());
                }
            }

            @Override public boolean hasPermission(String node, int defaultLevel) {
                return Permissions.checkSource(source, node, defaultLevel);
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
