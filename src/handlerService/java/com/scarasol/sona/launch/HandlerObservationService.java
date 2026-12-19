package com.scarasol.sona.launch;

import net.minecraftforge.fml.loading.FMLLoader;
import net.minecraftforge.forgespi.coremod.ICoreModFile;
import net.minecraftforge.forgespi.language.ILifecycleEvent;
import net.minecraftforge.forgespi.language.IModLanguageProvider;
import net.minecraftforge.forgespi.language.ModFileScanData;
import org.objectweb.asm.Type;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Forge 47 loads JarJar language providers before scanning, but initializes coremods after scanning. */
public final class HandlerObservationService implements IModLanguageProvider, ICoreModFile {
    private static final AtomicBoolean REGISTERED = new AtomicBoolean();
    private static final String HANDLER = "net/minecraftforge/items/IItemHandler";
    private static final String TX = "com/scarasol/sona/manager/RotTransactions";
    private static final String SCRIPT = "sona-handler.js";

    public HandlerObservationService() {
        if (REGISTERED.compareAndSet(false, true)) FMLLoader.getCoreModProvider().addCoreMod(this);
    }

    @Override public String name() { return "sona_handler_observation"; }
    @Override public Consumer<ModFileScanData> getFileVisitor() { return ignored -> {}; }
    @Override public <R extends ILifecycleEvent<R>> void consumeLifecycleEvent(Supplier<R> event) {}
    @Override public String getOwnerId() { return "sona"; }
    @Override public Path getPath() { return Path.of(SCRIPT); }

    @Override
    public Reader readCoreMod() throws IOException {
        if (FMLLoader.getLoadingModList().getModFileById("sona") == null) {
            return new StringReader("function initializeCoreMod() { return {}; }");
        }
        var script = getClass().getResourceAsStream("/" + SCRIPT);
        if (script == null) throw new IOException("Missing " + SCRIPT);
        return new InputStreamReader(script, StandardCharsets.UTF_8);
    }

    @Override
    public Reader getAdditionalFile(String name) throws IOException {
        if (!"targets.json".equals(name)) throw new IOException("Unknown observer resource " + name);
        Map<String, ModFileScanData.ClassData> classes = new HashMap<>();
        for (var file : FMLLoader.getLoadingModList().getModFiles()) {
            for (var data : file.getFile().getScanResult().getClasses()) {
                classes.put(data.clazz().getInternalName(), data);
            }
        }
        Set<String> targets = new TreeSet<>();
        for (String candidate : classes.keySet()) {
            if (candidate.startsWith("com/scarasol/sona/manager/RotItemHandlerWrapper")) continue;
            if (!handler(candidate, classes, new HashSet<>())) continue;
            // A handler can inherit its implementation from a non-handler superclass.
            for (String owner = candidate; owner != null && classes.containsKey(owner) && targets.add(owner); ) {
                Type parent = classes.get(owner).parent();
                owner = parent == null ? null : parent.getInternalName();
            }
        }
        if (!targets.contains("net/minecraftforge/items/ItemStackHandler") || !classes.containsKey(TX)) {
            throw new IOException("Incomplete Sona/Forge handler scan");
        }
        targets.add(TX);
        // ASMAPI.loadData evaluates its input. Encode every class name as data, including unusual JVM names.
        StringJoiner json = new StringJoiner(",", "{", "}");
        int i = 0;
        for (String target : targets) {
            StringBuilder value = new StringBuilder();
            for (char c : target.replace('/', '.').toCharArray()) {
                if (c >= 32 && c < 127 && c != '"' && c != '\\') value.append(c);
                else value.append(String.format("\\u%04x", (int) c));
            }
            json.add("\"t" + i++ + "\":\"" + value + "\"");
        }
        return new StringReader(json.toString());
    }

    private static boolean handler(String name, Map<String, ModFileScanData.ClassData> classes, Set<String> seen) {
        if (HANDLER.equals(name)) return true;
        if (!seen.add(name)) return false;
        var data = classes.get(name);
        if (data == null) return false;
        if (data.parent() != null && handler(data.parent().getInternalName(), classes, seen)) return true;
        for (Type iface : data.interfaces()) {
            if (handler(iface.getInternalName(), classes, seen)) return true;
        }
        return false;
    }
}
