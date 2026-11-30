package com.abhijeet.ai_knowledge_assistant;

import com.abhijeet.ai_knowledge_assistant.domain.User;
import com.abhijeet.ai_knowledge_assistant.repository.UserRepository;
import com.abhijeet.ai_knowledge_assistant.support.FakeAiConfig;
import com.abhijeet.ai_knowledge_assistant.support.TestPdfs;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Key points, study notes, comparing two documents, and a research report across documents. */
// Tests run with no relevance cutoff (see pom.xml); this class uses the real one, like NotFoundGuardTest.
@SpringBootTest(properties = {
        "app.vector-store.path=target/test-vectors/tools-${random.uuid}.json",
        "app.rag.min-score=0.5"})
@AutoConfigureMockMvc
@Import(FakeAiConfig.class)
class DocumentToolsTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private FakeAiConfig.RecordingChatModel chat;

    private final JsonMapper json = JsonMapper.builder().build();

    @AfterEach
    void reset() {
        chat.reply = "Answer [1]";
    }

    private String newUser() {
        String name = "t-" + UUID.randomUUID().toString().substring(0, 8);
        users.save(new User(name, "{noop}unused", name));
        return name;
    }

    private String upload(String u, String text) throws Exception {
        return json.readTree(mvc.perform(multipart("/api/rag/upload")
                        .file(new MockMultipartFile("file", "doc.pdf", "application/pdf", TestPdfs.pdf(text)))
                        .with(user(u).roles("USER")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString()).get("id").asText();
    }

    private JsonNode post(String u, String path, String body, int expected) throws Exception {
        var request = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .with(user(u).roles("USER"));
        if (body != null) {
            request = request.contentType(MediaType.APPLICATION_JSON).content(body);
        }
        String text = mvc.perform(request).andExpect(status().is(expected)).andReturn().getResponse().getContentAsString();
        return text.isEmpty() ? null : json.readTree(text);
    }

    private String lastPrompt() {
        return chat.prompts.get(chat.prompts.size() - 1);
    }

    @Test
    void keyPointsAreAShortListFromTheDocument() throws Exception {
        String u = newUser();
        String id = upload(u, "Photosynthesis lets plants turn light and water into sugar in their leaves.");
        chat.reply = "```json\n[\"Plants make sugar\", \"\", \"It needs light\"]\n```";

        JsonNode body = post(u, "/api/rag/documents/" + id + "/keypoints", null, 200);

        assertThat(body.get("points")).hasSize(2);
        assertThat(body.get("points").get(0).asText()).isEqualTo("Plants make sugar");
        assertThat(lastPrompt()).contains("Photosynthesis");
    }

    @Test
    void studyNotesAreReturnedAsText() throws Exception {
        String u = newUser();
        String id = upload(u, "Photosynthesis lets plants turn light and water into sugar in their leaves.");
        chat.reply = "## Photosynthesis\n- light to sugar";

        JsonNode body = post(u, "/api/rag/documents/" + id + "/notes", null, 200);

        assertThat(body.get("notes").asText()).startsWith("## Photosynthesis");
    }

    @Test
    void comparisonReadsBothDocumentsAndNeedsExactlyTwo() throws Exception {
        String u = newUser();
        String a = upload(u, "Apples grow on trees in orchards and are picked in the autumn.");
        String b = upload(u, "Oranges grow in warm climates and are picked in the winter.");
        chat.reply = "Both are fruit.";

        JsonNode body = post(u, "/api/rag/compare", "{\"documentIds\":[\"" + a + "\",\"" + b + "\"]}", 200);

        assertThat(body.get("comparison").asText()).isEqualTo("Both are fruit.");
        assertThat(lastPrompt()).contains("Apples").contains("Oranges");
        post(u, "/api/rag/compare", "{\"documentIds\":[\"" + a + "\"]}", 400);
        post(u, "/api/rag/compare", "{\"documentIds\":[\"" + a + "\",\"" + a + "\"]}", 400);
    }

    @Test
    void reportOnATopicCitesTheDocumentsItUsed() throws Exception {
        String u = newUser();
        String id = upload(u, "Lighthouses guide ships past rocks with a rotating lamp at night.");
        chat.reply = "# Lighthouses\nThey guide ships [1].";

        JsonNode body = post(u, "/api/rag/report",
                "{\"topic\":\"how lighthouses guide ships\",\"documentIds\":[\"" + id + "\"]}", 200);

        assertThat(body.get("report").asText()).contains("They guide ships [1]");
        assertThat(body.get("sources")).isNotEmpty();
        assertThat(body.get("sources").get(0).get("documentId").asText()).isEqualTo(id);
        post(u, "/api/rag/report", "{\"topic\":\"\"}", 400);
    }

    @Test
    void aReportWithNothingRelevantSaysSoWithoutCallingTheModel() throws Exception {
        String u = newUser();
        upload(u, "Lighthouses guide ships past rocks with a rotating lamp at night.");
        int calls = chat.prompts.size();
        JsonNode body = post(u, "/api/rag/report", "{\"topic\":\"cryptocurrency mining hardware\"}", 200);
        assertThat(body.get("found").asBoolean()).isFalse();
        assertThat(chat.prompts.size()).isEqualTo(calls);
    }

    @Test
    void anotherUsersDocumentIs404EverywhereAndNothingReachesTheModel() throws Exception {
        String owner = newUser();
        String intruder = newUser();
        String secret = upload(owner, "Private board minutes about the quarterly budget review.");
        String mine = upload(intruder, "My own notes about gardening, tomatoes and summer watering.");
        int calls = chat.prompts.size();

        post(intruder, "/api/rag/documents/" + secret + "/keypoints", null, 404);
        post(intruder, "/api/rag/documents/" + secret + "/notes", null, 404);
        post(intruder, "/api/rag/compare", "{\"documentIds\":[\"" + mine + "\",\"" + secret + "\"]}", 404);
        post(intruder, "/api/rag/report", "{\"topic\":\"budget\",\"documentIds\":[\"" + secret + "\"]}", 404);

        assertThat(chat.prompts.size()).isEqualTo(calls);
    }
}
