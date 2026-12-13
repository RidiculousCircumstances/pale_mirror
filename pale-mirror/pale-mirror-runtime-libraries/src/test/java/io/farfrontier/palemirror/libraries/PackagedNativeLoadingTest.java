package io.farfrontier.palemirror.libraries;

import cpw.mods.niofs.union.UnionFileSystemProvider;
import java.net.*;
import java.nio.file.*;
import java.nio.file.spi.FileSystemProvider;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/** The real NeoForge filesystem provider, with the actual shaded artifact. */
class PackagedNativeLoadingTest {
    @Test void failedNativeExtractionCannotPublishSuccessfulInitializationOrLoseItsCause() throws Exception {
        var artifact = Path.of(System.getProperty("packagedRuntime"));
        var jna = com.sun.jna.Platform.class.getProtectionDomain().getCodeSource().getLocation();
        try (var loader = new URLClassLoader(new URL[] { artifact.toUri().toURL(), jna }, ClassLoader.getPlatformClassLoader()) {
            @Override public URL getResource(String name) {
                if (!name.startsWith("ortools-")) return super.getResource(name);
                try { return new URL("jar:" + artifact.toUri() + "!/missing-native-resources/"); }
                catch (MalformedURLException failure) { throw new IllegalStateException(failure); }
            }
        }) {
            var load = loader.loadClass("com.google.ortools.Loader").getMethod("loadNativeLibraries");
            for (int attempt = 0; attempt < 2; attempt++) {
                var invocation = assertThrows(java.lang.reflect.InvocationTargetException.class, () -> load.invoke(null));
                var failure = assertInstanceOf(UnsatisfiedLinkError.class, invocation.getCause());
                assertTrue(java.util.Arrays.stream(failure.getSuppressed()).anyMatch(cause -> cause instanceof java.io.IOException),
                        "the extraction failure must survive instead of surfacing as a later missing JNI function");
            }
        }
    }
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
