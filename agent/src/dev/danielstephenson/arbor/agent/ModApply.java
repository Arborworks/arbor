package dev.danielstephenson.arbor.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * Applies a staged mod set (docs/mod-set-sync.md, section 4) in the agent's premain, before any mod loads, with a
 * backup first and an automatic rollback. Nothing is ever deleted except the oldest backup copies beyond five:
 * replaced and extra jars move to {@code mods-disabled/}, and a failed or abandoned new set is moved there too.
 */
final class ModApply {
    static final int KEEP_BACKUPS = 5;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    private ModApply() {}

    enum Outcome { NOTHING_PENDING, APPLIED, FAILED, ROLLED_BACK }

    record Result(Outcome outcome, String message) {}

    private static Path staged(Path modsDir) {
        return modsDir.toAbsolutePath().normalize().resolveSibling("mods-staged");
    }

    /**
     * Runs before the mods load. First, a set applied last time that never reached the title screen is rolled back;
     * then a pending stage is applied. Never throws: a problem is returned (and logged by the caller).
     */
    static Result atLaunch(Path modsDir, Consumer<String> log) {
        return atLaunch(modsDir, log, LocalDateTime::now);
    }

    static Result atLaunch(Path modsDir, Consumer<String> log, java.util.function.Supplier<LocalDateTime> clock) {
        try {
            Path state = staged(modsDir).resolve("applied.json");
            if (Files.isRegularFile(state)) {
                java.util.Map<String, Object> applied = readMap(state);
                if ("probation".equals(applied.get("status"))) {
                    return rollBack(modsDir, applied, log, clock.get());
                }
            }
            Path pending = staged(modsDir).resolve("pending.json");
            if (!Files.isRegularFile(pending)) {
                return new Result(Outcome.NOTHING_PENDING, "");
            }
            java.util.Map<String, Object> p = readMap(pending);
            Object fp = p.get("fingerprint");
            if (!ModStage.PENDING_FORMAT.equals(p.get("format")) || !(fp instanceof String f) || !f.matches("[0-9a-f]{12}")) {
                Files.move(pending, pending.resolveSibling("pending.json.unreadable"), StandardCopyOption.REPLACE_EXISTING);
                return new Result(Outcome.FAILED, "mods-staged/pending.json is not a pending slot; it was set aside");
            }
            return apply(modsDir, staged(modsDir).resolve(f), log, clock.get());
        } catch (IOException | RuntimeException e) {
            return new Result(Outcome.FAILED, "mod set apply failed: " + e);
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Map<String, Object> readMap(Path file) throws IOException {
        Object o;
        try {
            o = Json.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            throw new IOException(file.getFileName() + " is not readable JSON: " + e.getMessage());
        }
        if (!(o instanceof java.util.Map<?, ?>)) {
            throw new IOException(file.getFileName() + " is not a JSON object");
        }
        return (java.util.Map<String, Object>) o;
    }

    /** Applies the plan in {@code stage}: verify, back up, move aside, copy in, check; any failure restores the backup. */
    static Result apply(Path modsDir, Path stage, Consumer<String> log, LocalDateTime now) throws IOException {
        Path mods = modsDir.toAbsolutePath().normalize();
        Path root = mods.resolveSibling("mods-staged");
        ModStage.Plan plan;
        try {
            plan = ModStage.Plan.parse(Files.readString(stage.resolve("plan.json"), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException e) {
            return finish(root, new Result(Outcome.FAILED, "the staged plan is unreadable (" + e.getMessage() + "); nothing was changed"));
        }
        for (ModStage.Add a : plan.add()) {
            Path f = stage.resolve(a.file());
            if (!Files.isRegularFile(f) || !ModSet.fileSha256(f).equals(a.sha256())) {
                return finish(root, new Result(Outcome.FAILED, "the staged file " + a.file()
                        + " is missing or does not match its hash; nothing was changed"));
            }
        }
        for (String name : plan.moveAside()) {
            if (!Files.isRegularFile(mods.resolve(name))) {
                log.accept("modsync: " + name + " is already gone from mods/; skipped");
            }
        }
        Files.createDirectories(mods);
        String stamp = STAMP.format(now);
        Path backup = mods.resolveSibling("mods-backup").resolve(stamp);
        copyTree(mods, backup);
        log.accept("modsync: backup of mods/ in mods-backup/" + stamp + "/");
        Path disabled = mods.resolveSibling("mods-disabled").resolve(stamp);
        try {
            for (String name : plan.moveAside()) {
                Path from = mods.resolve(name);
                if (Files.isRegularFile(from)) {
                    Files.createDirectories(disabled);
                    Files.move(from, disabled.resolve(name));
                    log.accept("modsync: moved aside " + name + " to mods-disabled/" + stamp + "/");
                }
            }
            for (ModStage.Add a : plan.add()) {
                Path to = mods.resolve(a.file());
                Files.copy(stage.resolve(a.file()), to, StandardCopyOption.REPLACE_EXISTING);
                log.accept("modsync: installed " + a.file());
            }
            List<ModSet.Entry> now2 = ModSet.scan(mods, s -> { });
            for (ModStage.Add a : plan.add()) {
                if (now2.stream().noneMatch(e -> e.id().equals(a.id()) && e.sha256().equals(a.sha256()))) {
                    throw new IOException(a.id() + " is not in place after the change");
                }
            }
            if (plan.matchExactly() && !ModSet.fingerprint(now2).equals(plan.fingerprint())) {
                throw new IOException("after the change the set is " + ModSet.fingerprint(now2) + ", expected " + plan.fingerprint());
            }
        } catch (IOException | RuntimeException e) {
            restore(mods, backup, mods.resolveSibling("mods-disabled").resolve(stamp + "-failed"), log);
            return finish(root, new Result(Outcome.FAILED, "applying the staged mod set failed (" + e.getMessage()
                    + "); the previous mods were restored"));
        }
        StageState.write(root, plan.fingerprint(), stamp, "probation");
        Files.deleteIfExists(root.resolve("pending.json"));
        pruneBackups(mods.resolveSibling("mods-backup"), KEEP_BACKUPS);
        return new Result(Outcome.APPLIED, "applied the staged mod set " + plan.fingerprint() + " (" + plan.add().size()
                + " installed, " + plan.moveAside().size() + " moved aside); backup mods-backup/" + stamp + "/");
    }

    /** The pending slot is cleared after a failure, so a broken stage is not retried on every launch. */
    private static Result finish(Path root, Result r) throws IOException {
        Path pending = root.resolve("pending.json");
        if (Files.isRegularFile(pending)) {
            Files.move(pending, root.resolve("pending.json.failed"), StandardCopyOption.REPLACE_EXISTING);
        }
        return r;
    }

    private static Result rollBack(Path modsDir, java.util.Map<String, Object> applied, Consumer<String> log, LocalDateTime now)
            throws IOException {
        Path mods = modsDir.toAbsolutePath().normalize();
        Path root = mods.resolveSibling("mods-staged");
        String stamp = String.valueOf(applied.get("stamp"));
        if (!stamp.matches("[0-9]{8}-[0-9]{6}")) {
            throw new IOException("applied.json has no usable backup stamp");
        }
        Path backup = mods.resolveSibling("mods-backup").resolve(stamp);
        if (!Files.isDirectory(backup)) {
            StageState.write(root, String.valueOf(applied.get("fingerprint")), stamp, "backup-missing");
            return new Result(Outcome.FAILED, "the last mod set never reached the title screen, but its backup mods-backup/"
                    + stamp + "/ is gone; nothing was changed");
        }
        restore(mods, backup, mods.resolveSibling("mods-disabled").resolve(stamp + "-failed"), log);
        StageState.write(root, String.valueOf(applied.get("fingerprint")), stamp, "rolled-back");
        return new Result(Outcome.ROLLED_BACK, "the mod set applied at " + stamp + " never reached the title screen; the previous mods"
                + " were restored from mods-backup/" + stamp + "/ (the new ones are in mods-disabled/" + stamp + "-failed/)");
    }

    /**
     * Makes {@code mods} equal to {@code backup} without deleting: any file whose bytes differ from the backup's, or
     * that the backup does not have, moves to {@code failed}; files the backup has and {@code mods} lacks are copied back.
     */
    static void restore(Path mods, Path backup, Path failed, Consumer<String> log) throws IOException {
        Files.createDirectories(mods);
        try (Stream<Path> now = Files.list(mods)) {
            for (Path f : now.filter(Files::isRegularFile).toList()) {
                Path was = backup.resolve(f.getFileName().toString());
                if (!Files.isRegularFile(was) || Files.mismatch(f, was) != -1L) {
                    Files.createDirectories(failed);
                    Files.move(f, failed.resolve(f.getFileName().toString()));
                }
            }
        }
        try (Stream<Path> was = Files.list(backup)) {
            for (Path f : was.filter(Files::isRegularFile).toList()) {
                Path to = mods.resolve(f.getFileName().toString());
                if (!Files.exists(to)) {
                    Files.copy(f, to);
                }
            }
        }
        log.accept("modsync: mods/ restored from " + backup.getFileName());
    }

    private static void copyTree(Path from, Path to) throws IOException {
        Files.createDirectories(to);
        try (Stream<Path> files = Files.walk(from)) {
            for (Path f : files.toList()) {
                Path dest = to.resolve(from.relativize(f).toString());
                if (Files.isDirectory(f)) {
                    Files.createDirectories(dest);
                } else {
                    Files.copy(f, dest, StandardCopyOption.COPY_ATTRIBUTES);
                }
            }
        }
    }

    private static void pruneBackups(Path backups, int keep) {
        try (Stream<Path> dirs = Files.list(backups)) {
            List<Path> sets = new ArrayList<>(dirs.filter(Files::isDirectory).sorted(Comparator.reverseOrder()).toList());
            for (Path old : sets.subList(Math.min(keep, sets.size()), sets.size())) {
                try (Stream<Path> walk = Files.walk(old)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
                }
            }
        } catch (IOException | RuntimeException e) {
            // keeping an extra backup is harmless
        }
    }

    /** The title screen was reached: a set on probation is confirmed. */
    static boolean confirm(Path modsDir) {
        try {
            Path root = staged(modsDir);
            Path state = root.resolve("applied.json");
            if (!Files.isRegularFile(state)) {
                return false;
            }
            java.util.Map<String, Object> applied = readMap(state);
            if (!"probation".equals(applied.get("status"))) {
                return false;
            }
            StageState.write(root, String.valueOf(applied.get("fingerprint")), String.valueOf(applied.get("stamp")), "confirmed");
            return true;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    /** The status of the last apply for the Mods screen: confirmed, rolled-back, probation or empty. */
    static String lastStatus(Path modsDir) {
        try {
            Path state = staged(modsDir).resolve("applied.json");
            return Files.isRegularFile(state) ? String.valueOf(readMap(state).get("status")) : "";
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    /** {@code applied.json}. */
    static final class StageState {
        private StageState() {}

        static void write(Path root, String fingerprint, String stamp, String status) throws IOException {
            Files.createDirectories(root);
            ModStage.writeAtomic(root.resolve("applied.json"), "{\"fingerprint\": " + ModStage.q(fingerprint) + ", \"stamp\": "
                    + ModStage.q(stamp) + ", \"backup\": " + ModStage.q("mods-backup/" + stamp) + ", \"status\": " + ModStage.q(status) + "}\n");
        }
    }
}
