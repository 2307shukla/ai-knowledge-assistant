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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Flashcards and quizzes from one document, and very long answers in chat history. */
@SpringBootTest(properties = "app.vector-store.path=target/test-vectors/study-${random.uuid}.json")
@AutoConfigureMockMvc
@Import(FakeAiConfig.class)
class StudyAndHistoryTest {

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
        String name = "st-" + UUID.randomUUID().toString().substring(0, 8);
        users.save(new User(name, "{noop}unused", name));
        return name;
    }

    private String upload(String username) throws Exception {
        String body = mvc.perform(multipart("/api/rag/upload")
                        .file(new MockMultipartFile("file", "bio.pdf", "application/pdf",
                                TestPdfs.pdf("Photosynthesis lets plants turn light and water into sugar.")))
                        .with(user(username).roles("USER")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asText();
    }

    private JsonNode make(String username, String id, String kind, int expected) throws Exception {
        return json.readTree(mvc.perform(post("/api/rag/documents/" + id + "/" + kind)
                        .with(user(username).roles("USER")))
                .andExpect(status().is(expected)).andReturn().getResponse().getContentAsString());
    }

    @Test
    void flashcardsComeFromTheDocumentEvenWhenTheModelWrapsItsJsonInACodeFence() throws Exception {
        String u = newUser();
        String id = upload(u);
        chat.reply = "```json\n[{\"question\":\"What do plants make?\",\"answer\":\"Sugar\"},"
                + "{\"question\":\"\",\"answer\":\"x\"}]\n```";

        JsonNode body = make(u, id, "flashcards", 200);

        assertThat(body.get("cards")).hasSize(1);
        assertThat(body.get("cards").get(0).get("question").asText()).isEqualTo("What do plants make?");
        assertThat(body.get("cards").get(0).get("answer").asText()).isEqualTo("Sugar");
        assertThat(chat.prompts.get(chat.prompts.size() - 1)).contains("Photosynthesis");
    }

    @Test
    void quizKeepsOnlyQuestionsWithFourOptionsAndAValidAnswer() throws Exception {
        String u = newUser();
        String id = upload(u);
        chat.reply = "[{\"question\":\"Plants make?\",\"options\":[\"Sugar\",\"Salt\",\"Sand\",\"Steel\"],\"answer\":0},"
                + "{\"question\":\"Bad index\",\"options\":[\"a\",\"b\",\"c\",\"d\"],\"answer\":4},"
                + "{\"question\":\"Too few\",\"options\":[\"a\",\"b\"],\"answer\":0}]";

        JsonNode body = make(u, id, "quiz", 200);

        assertThat(body.get("questions")).hasSize(1);
        assertThat(body.get("questions").get(0).get("options")).hasSize(4);
        assertThat(body.get("questions").get(0).get("answer").asInt()).isZero();
    }

    @Test
    void anUnusableModelReplyIsAnErrorNotAnEmptySet() throws Exception {
        String u = newUser();
        String id = upload(u);
        chat.reply = "Sorry, I cannot do that.";
        make(u, id, "flashcards", 502);
        make(u, id, "quiz", 502);
    }

    @Test
    void anotherUsersDocumentIs404AndNothingReachesTheModel() throws Exception {
        String owner = newUser();
        String intruder = newUser();
        String id = upload(owner);
        int before = chat.prompts.size();
        for (String kind : new String[] {"flashcards", "quiz"}) {
            mvc.perform(post("/api/rag/documents/" + id + "/" + kind).with(user(intruder).roles("USER")))
                    .andExpect(status().isNotFound());
        }
        assertThat(chat.prompts.size()).isEqualTo(before);
    }

    @Test
    void summaryReadsTheWholeOfALongDocumentNotOnlyItsStart() throws Exception {
        String u = newUser();
        String[] pages = new String[40];
        for (int i = 0; i < pages.length; i++) {
            pages[i] = (i == 39 ? "ZEBRAFINALE closes the report. " : "Filler sentence about ordinary things. ").repeat(15);
        }
        String body = mvc.perform(multipart("/api/rag/upload")
                        .file(new MockMultipartFile("file", "long.pdf", "application/pdf", TestPdfs.pdf(pages)))
                        .with(user(u).roles("USER")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();

        mvc.perform(get("/api/rag/documents/" + json.readTree(body).get("id").asText() + "/summary")
                .with(user(u).roles("USER"))).andExpect(status().isOk());

        String prompt = chat.prompts.get(chat.prompts.size() - 1);
        assertThat(prompt).contains("ZEBRAFINALE");
        assertThat(prompt.length()).isLessThan(14000);
    }

    @Test
    void aVeryLongAnswerIsStillSavedToHistory() throws Exception {
        String u = newUser();
        long conversation = json.readTree(mvc.perform(post("/api/conversations").with(user(u).roles("USER")))
                .andReturn().getResponse().getContentAsString()).get("id").asLong();
        chat.reply = "word ".repeat(2500);

        mvc.perform(post("/api/conversations/" + conversation + "/messages").with(user(u).roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"tell me everything\"}"))
                .andExpect(status().isOk());

        JsonNode history = json.readTree(mvc.perform(get("/api/conversations/" + conversation + "/messages")
                        .with(user(u).roles("USER"))).andReturn().getResponse().getContentAsString());
        assertThat(history).hasSize(2);
        assertThat(history.get(1).get("content").asText()).startsWith("word ").endsWith("(shortened)");
    }
}
