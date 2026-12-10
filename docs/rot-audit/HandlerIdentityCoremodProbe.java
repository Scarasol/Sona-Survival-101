import cpw.mods.modlauncher.api.ITransformer;
import net.minecraftforge.coremod.CoreModProvider;
import net.minecraftforge.forgespi.coremod.ICoreModFile;
import java.io.Reader;
import java.io.StringReader;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Exercises the real installed Forge coremod engine without changing the mod.
 */
public class HandlerIdentityCoremodProbe {
    public static void main(String[] args) {
        String script = """
            var blocked = [];
            var classes = [
                'net.minecraftforge.fml.loading.FMLLoader',
                'java.nio.file.Files',
                'java.util.jar.JarFile',
                'java.lang.ClassLoader'
            ];
            for (var i = 0; i < classes.length; i++) {
                try {
                    Java.type(classes[i]);
                } catch (e) {
                    blocked.push(classes[i]);
                }
            }
            function initializeCoreMod() {
                if (blocked.length != classes.length) throw 'Unexpected allowed classes';
                return {
                    handlers: {
                        target: {type: 'CLASS', names: function(target) {
                            return [ 'net.minecraftforge.items.ItemStackHandler',
                                     'com.example.*' ];
                        }},
                        transformer: function(node) { return node; }
                    }
                };
            }
            """;
        CoreModProvider provider = new CoreModProvider();
        provider.addCoreMod(new ICoreModFile() {
            @Override public String getOwnerId() { return "probe"; }
            @Override public Reader readCoreMod() { return new StringReader(script); }
            @Override public Path getPath() { return Path.of("probe.js"); }
            @Override public Reader getAdditionalFile(String path) {
                throw new AssertionError("Unexpected resource lookup " + path);
            }
        });
        var transformers = provider.getCoreModTransformers();
        if (transformers.size() != 1) throw new AssertionError("Coremod names did not initialize");
        Set<String> targets = transformers.stream().flatMap(t -> t.targets().stream())
                .map(ITransformer.Target::getClassName).collect(Collectors.toSet());
        System.out.println("Actual coremod targets: " + targets);
        if (!targets.equals(Set.of("net.minecraftforge.items.ItemStackHandler", "com.example.*"))) {
            throw new AssertionError("Unexpected target resolution");
        }
        System.out.println("PASS: exact target names, wildcard retained literally, four discovery classes unavailable.");
    }
}
