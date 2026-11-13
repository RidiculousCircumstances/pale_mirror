package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import static org.junit.jupiter.api.Assertions.*;

class CombatTraceRetentionTest {
    @TempDir Path directory;

    @Test void repeatedWrapDeletesOldestOwnedFilesIncludingInterruptedCapturesAndPreservesOtherFiles() throws Exception {
        var old=new ArrayList<Path>();
        for(int i=0;i<16;i++) {
            var path=directory.resolve("combat-"+new UUID(0,i)+".jsonl");
            // The oldest file represents a process crash before the footer.
            Files.writeString(path,i==0?"{\"kind\":\"capture_start\"}\n":"old completed capture\n");
            Files.setLastModifiedTime(path,FileTime.fromMillis(1000+i));old.add(path);
        }
        var unrelated=Files.writeString(directory.resolve("notes.jsonl"),"keep");
        var matchingDirectory=Files.createDirectory(directory.resolve("combat-"+new UUID(1,1)+".jsonl"));
        var link=Files.createSymbolicLink(directory.resolve("combat-"+new UUID(1,2)+".jsonl"),unrelated);
        for(int i=0;i<20;i++) {
            var capture=new CombatTraceCapture(directory,30,new JsonObject());
            try {
                capture.readiness().toCompletableFuture().get(15,TimeUnit.SECONDS);
                assertEquals(16,ownedRegularCount());
                assertFalse(Files.exists(old.get(Math.min(i,15))),"oldest retained capture must be evicted, even without a footer");
                assertTrue(Files.exists(capture.json));
            } finally { capture.finish("OPERATOR_STOP"); }
            capture.completion().toCompletableFuture().get(15,TimeUnit.SECONDS);
            assertTrue(capture.status().startsWith("SAVED"));
        }
        assertEquals("keep",Files.readString(unrelated));assertTrue(Files.isSymbolicLink(link));assertTrue(Files.isDirectory(matchingDirectory));
    }

    @Test void queuedCaptureCannotEvictTheStillActiveWriter() throws Exception {
        var active=new CombatTraceCapture(directory,600,new JsonObject());
        active.readiness().toCompletableFuture().get(15,TimeUnit.SECONDS);
        for(int i=0;i<15;i++)Files.writeString(directory.resolve("combat-"+new UUID(0,i)+".jsonl"),"old\n");
        Files.setLastModifiedTime(active.json,FileTime.fromMillis(1));
        var next=new CombatTraceCapture(directory,600,new JsonObject());
        try {
            assertFalse(next.readiness().toCompletableFuture().isDone(),"rotation must wait for the sole active writer to close");
            assertTrue(Files.exists(active.json));assertTrue(active.running());
            active.record("position",new JsonObject());active.finish("OPERATOR_STOP");
            active.completion().toCompletableFuture().get(15,TimeUnit.SECONDS);
            next.readiness().toCompletableFuture().get(15,TimeUnit.SECONDS);
            assertEquals(16,ownedRegularCount());
        } finally { active.finish("OPERATOR_STOP");next.finish("OPERATOR_STOP"); }
        next.completion().toCompletableFuture().get(15,TimeUnit.SECONDS);
    }

    private long ownedRegularCount() throws Exception {
        try(var paths=Files.list(directory)) {
            return paths.filter(path->path.getFileName().toString().startsWith("combat-") && Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)).count();
        }
    }
}
