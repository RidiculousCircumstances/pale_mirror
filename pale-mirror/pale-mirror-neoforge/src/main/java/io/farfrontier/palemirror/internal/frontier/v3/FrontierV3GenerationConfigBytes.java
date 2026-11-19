package io.farfrontier.palemirror.internal.frontier.v3;

import com.google.gson.Gson;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.Properties;
import java.util.TreeMap;

/** Effective Java-properties values: store() timestamps and comments are not generation inputs.
 * Other formats retain their exact bytes until their interpretation has an explicit owner. */
final class FrontierV3GenerationConfigBytes {
    static List<Path> files(Path directory)throws IOException {
        var tasks=directory.resolve("chunky").resolve("tasks");
        try(var walk=Files.walk(directory)) {
            // Chunky's derived job progress changes while generating and saving;
            // it is not a worldgen setting. Keep the actual Chunky config included.
            return walk.filter(Files::isRegularFile).filter(path->!directory.getFileName().toString().equals("config") || !path.startsWith(tasks))
                    .limit(16_385).sorted().toList();
        }
    }
    static byte[] canonical(Path path,byte[] content)throws IOException {
        if(!path.getFileName().toString().endsWith(".properties"))return content;
        var properties=new Properties();
        properties.load(new ByteArrayInputStream(content));
        var values=new TreeMap<String,String>();
        for(var name:properties.stringPropertyNames())values.put(name,properties.getProperty(name));
        return new Gson().toJson(values).getBytes(StandardCharsets.UTF_8);
    }
    private FrontierV3GenerationConfigBytes() { }
}
