package io.farfrontier.palemirror.internal.frontier.v3;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class FrontierV3GenerationConfigBytesTest {
    private static byte[] canonical(String text)throws Exception {
        return FrontierV3GenerationConfigBytes.canonical(Path.of("zfastnoise.mixin.properties"),text.getBytes(StandardCharsets.UTF_8));
    }
    @Test void generatedDateOrderingAndEscapingDoNotChangeEffectiveProperties()throws Exception {
        var first=canonical("#Mon Nov 09 02:46:56 ALMT 2026\nterrain.fast=true\nother.value=hello\\u0020world\n");
        var restarted=canonical("#Mon Nov 09 02:54:15 ALMT 2026\r\nother.value:hello world\r\nterrain.fast = true\r\n");
        assertArrayEquals(first,restarted);
        assertArrayEquals(canonical("terrain.fast=false\nterrain.fast=true\n"),canonical("terrain.fast=true\n"));
    }
    @Test void aChangedGenerationOptionStillChangesTheFingerprintInput()throws Exception {
        assertFalse(Arrays.equals(canonical("terrain.fast=true\n"),canonical("terrain.fast=false\n")));
        assertFalse(Arrays.equals(canonical("terrain.fast=true\n"),canonical("other.fast=true\n")));
    }
    @Test void unknownFormatsRetainTheirExactBytesAndMalformedPropertiesRefuse()throws Exception {
        byte[] bytes="{\"example\":1}".getBytes(StandardCharsets.UTF_8);
        assertArrayEquals(bytes,FrontierV3GenerationConfigBytes.canonical(Path.of("tectonic.json"),bytes));
        assertThrows(IllegalArgumentException.class,()->canonical("terrain.fast=\\uZZZZ\n"));
    }
}
