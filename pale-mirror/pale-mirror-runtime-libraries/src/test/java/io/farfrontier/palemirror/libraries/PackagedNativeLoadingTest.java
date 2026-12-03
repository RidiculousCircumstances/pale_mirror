package io.farfrontier.palemirror.libraries;

import cpw.mods.niofs.union.UnionFileSystemProvider;
import java.net.*;
import java.nio.file.*;
import java.nio.file.spi.FileSystemProvider;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The real NeoForge filesystem provider, with the actual shaded artifact. */
class PackagedNativeLoadingTest {
    @Test void solvesUsingAnAlreadyMountedNeoForgeResourceFilesystem() throws Exception {
        var artifact = Path.of(System.getProperty("packagedRuntime"));
        var provider = (UnionFileSystemProvider) FileSystemProvider.installedProviders().stream()
                .filter(p -> p.getScheme().equals("union")).findFirst().orElseThrow();
        var jna = com.sun.jna.Platform.class.getProtectionDomain().getCodeSource().getLocation();
        try (var mount = provider.newFileSystem(null, artifact);
             var loader = new URLClassLoader(new URL[] { artifact.toUri().toURL(), jna }, ClassLoader.getPlatformClassLoader()) {
                 @Override public URL getResource(String name) {
                     if (!name.startsWith("ortools-")) return super.getResource(name);
                     try {
                         var uri = mount.getPath("/" + name).toUri();
                         return new URL(null, uri.toString(), new URLStreamHandler() {
                             @Override protected URLConnection openConnection(URL url) { throw new UnsupportedOperationException(); }
                         });
                     } catch (MalformedURLException failure) { throw new IllegalStateException(failure); }
                 }
             }) {
            var resource = loader.getResource("ortools-" + com.sun.jna.Platform.RESOURCE_PREFIX + "/");
            assertEquals("union", resource.getProtocol());
            assertThrows(IllegalArgumentException.class, () -> FileSystems.newFileSystem(resource.toURI(), java.util.Map.of()),
                    "the upstream loader's create-first operation is invalid for the real mounted provider");
            loader.loadClass("com.google.ortools.Loader").getMethod("loadNativeLibraries").invoke(null);
            var type = loader.loadClass("com.google.ortools.sat.CpModel");
            var argument = loader.loadClass("com.google.ortools.sat.LinearArgument");
            var model = type.getConstructor().newInstance();
            var output = type.getMethod("newIntVar", long.class, long.class, String.class).invoke(model, 0L, 2L, "output");
            type.getMethod("maximize", argument).invoke(model, output);
            var solverType = loader.loadClass("com.google.ortools.sat.CpSolver");
            var solver = solverType.getConstructor().newInstance();
            assertEquals("OPTIMAL", solverType.getMethod("solve", type).invoke(solver, model).toString());
            assertEquals(2L, solverType.getMethod("value", argument).invoke(solver, output));
        }
    }
}
