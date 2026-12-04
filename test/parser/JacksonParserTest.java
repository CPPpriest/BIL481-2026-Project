package parser;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class JacksonParserTest {

    @Test
    void parseJson_validJson_returnsTree() throws IOException {
        JsonNode node = JacksonParser.parseJson("{\"name\":\"lodash\",\"version\":\"4.17.21\"}");
        assertEquals("lodash", node.path("name").asText());
        assertEquals("4.17.21", node.path("version").asText());
    }

    @Test
    void parseJson_invalidEmptyDuplicateOrTrailing_throwsIOException() {
        assertThrows(IOException.class, () -> JacksonParser.parseJson("   "));
        assertThrows(IOException.class, () -> JacksonParser.parseJson("{\"a\":1,\"a\":2}"));
        assertThrows(IOException.class, () -> JacksonParser.parseJson("{\"a\":1} {\"b\":2}"));
        assertThrows(IOException.class, () -> JacksonParser.parseJson("{broken"));
    }

    @Test
    void parsePolicy_validYaml_returnsObjectNode() throws IOException {
        String yaml = """
            project_license: "PROPRIETARY"
            distribution_mode: "DISTRIBUTED_BINARY"
            thresholds:
              block: "HIGH"
            """;

        ObjectNode policy = JacksonParser.parsePolicy(yaml);
        assertEquals("PROPRIETARY", policy.path("project_license").asText());
        assertEquals("HIGH", policy.path("thresholds").path("block").asText());
    }

    @Test
    void parsePolicy_nonMappingRootOrDuplicateKeys_throwsIOException() {
        assertThrows(IOException.class, () -> JacksonParser.parsePolicy("- item1\n- item2\n"));
        assertThrows(IOException.class, () -> JacksonParser.parsePolicy("block: HIGH\nblock: LOW\n"));
    }

    @Test
    void readPolicy_readsUtf8FileAndUtf8WithBom(@TempDir Path tempDir) throws IOException {
        Path policyFile = tempDir.resolve("yztr-policy.yml");
        String bomAndYaml = "\uFEFFproject_license: MIT\ndistribution_mode: INTERNAL\n";
        Files.writeString(policyFile, bomAndYaml, StandardCharsets.UTF_8);

        ObjectNode policy = JacksonParser.readPolicy(policyFile);
        assertEquals("MIT", policy.path("project_license").asText());
        assertEquals("INTERNAL", policy.path("distribution_mode").asText());
    }
}