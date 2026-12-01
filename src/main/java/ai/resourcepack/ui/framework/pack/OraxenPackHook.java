package ai.resourcepack.ui.framework.pack;

import ai.resourcepack.common.shader.PackSource;
import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.server.PluginEnableEvent;
import org.bukkit.plugin.Plugin;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;

/** Optional adapter to Oraxen's pre-ZIP event. Resolve its types only when this integration is enabled. */
final class OraxenPackHook implements Listener {
    private final Plugin owner;
    private final Path betterHud;
    private final byte[] freshMcGui;
    private volatile MergeCheck check;
    private boolean attached;

    private OraxenPackHook(Plugin owner, Path betterHud, byte[] freshMcGui) {
        this.owner = owner;
        this.betterHud = betterHud;
        this.freshMcGui = freshMcGui;
    }

    static Runnable register(Plugin owner, Path betterHud, byte[] freshMcGui) {
        OraxenPackHook hook = new OraxenPackHook(owner, betterHud, freshMcGui);
        var manager = Bukkit.getPluginManager();
        manager.registerEvents(hook, owner);
        Plugin oraxen = manager.getPlugin("Oraxen");
        if (oraxen != null) hook.attach(oraxen);
        else owner.getLogger().warning("Oraxen is not loaded. BetterHud shader integration is waiting for Oraxen.");
        return () -> {
            MergeCheck current = hook.check;
            if (current != null) current.run();
        };
    }

    @EventHandler
    public void enabled(PluginEnableEvent event) {
        if (!attached && event.getPlugin().getName().equals("Oraxen")) attach(event.getPlugin());
    }

    private void attach(Plugin oraxen) {
        try {
            ClassLoader loader = oraxen.getClass().getClassLoader();
            var event = Class.forName("io.th0rgal.oraxen.api.events.OraxenPackGeneratedEvent", false, loader).asSubclass(Event.class);
            var file = Class.forName("io.th0rgal.oraxen.utils.VirtualFile", false, loader);
            var output = event.getMethod("getOutput");
            var path = file.getMethod("getPath");
            var read = file.getMethod("getInputStream");
            var restore = file.getMethod("setInputStream", InputStream.class);
            var create = file.getConstructor(String.class, String.class, InputStream.class);
            Bukkit.getPluginManager().registerEvent(event, this, EventPriority.HIGHEST,
                    (listener, fired) -> merge(fired, output, path, read, restore, create), owner);
            attached = true;
        } catch (ReflectiveOperationException | LinkageError | RuntimeException e) {
            owner.getLogger().log(Level.WARNING, "Oraxen pre-upload shader integration could not be registered", e);
        }
    }

    @SuppressWarnings("unchecked") // Oraxen exposes a mutable List<VirtualFile>; its API is optional.
    private void merge(Event event, Method output, Method path, Method read, Method restore, Constructor<?> create) {
        try {
            PackSource hud = PackSource.read("BetterHud", betterHud)
                    .orElseThrow(() -> new IOException("Unreadable BetterHud output: " + betterHud));
            var files = (List<Object>) output.invoke(event);
            var names = new IdentityHashMap<Object, String>();
            var inspected = new LinkedHashMap<String, byte[]>();
            for (Object file : files) {
                String name = (String) path.invoke(file);
                names.put(file, name);
                if (!OraxenPackMerge.inspect(name)) continue;
                try (var input = (InputStream) read.invoke(file)) {
                    if (input == null) throw new IOException("Unreadable Oraxen asset: " + name);
                    byte[] data = input.readAllBytes();
                    restore.invoke(file, new ByteArrayInputStream(data));
                    inspected.put(name, data);
                }
            }
            var prepared = OraxenPackMerge.prepare(freshMcGui, hud, inspected);
            Map<String, byte[]> replacements = prepared.files();
            var verification = new MergeCheck(owner.getDataFolder().toPath().toAbsolutePath().getParent(),
                    prepared.shaderReference(), owner.getLogger(), name -> name.equals("Oraxen"));
            List<Object> finalFiles = new ArrayList<>(files.size() + replacements.size());
            for (Object file : files) if (!replacements.containsKey(names.get(file))) finalFiles.add(file);
            for (var replacement : replacements.entrySet()) {
                String name = replacement.getKey();
                int slash = name.lastIndexOf('/');
                finalFiles.add(create.newInstance(slash < 0 ? "" : name.substring(0, slash), name.substring(slash + 1),
                        new ByteArrayInputStream(replacement.getValue())));
            }
            files.clear();
            files.addAll(finalFiles);
            check = verification;
            owner.getLogger().info("Merged MC GUI and BetterHud text shaders into Oraxen's output (1.21.11 to 26.3).");
        } catch (ReflectiveOperationException | IOException | RuntimeException e) {
            owner.getLogger().log(Level.SEVERE, "Oraxen shader integration failed; the generated pack does not contain the verified merge", e);
        }
    }
}
