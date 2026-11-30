package wordbook.backend.api.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.ResponseFormat;
import tools.jackson.databind.json.JsonMapper;
import wordbook.backend.domain.word.dto.WordResponseDTO;
import wordbook.backend.domain.word.dto.WordSearchRequestDTO;
import wordbook.backend.error.ErrorCode;
import wordbook.backend.error.api.AIUnavailableException;
import wordbook.backend.error.api.WordRejectedException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

//AI 응답(status) 처리와 프롬프트 조립을 검증한다. ChatModel을 mock으로 두고 실제 ChatClient를 거치므로 OpenAI 호출은 없다.
//모델이 "맞게 판단하는지"는 여기서 확인하지 않는다 → docs/notes/prompt-eval.md
class ChatClientServiceResponseTest {

    private ChatModel chatModel;
    private ChatClientService chatClientService;
    private final WordSearchRequestDTO request = new WordSearchRequestDTO("ran", "English", "달리다", "운동");

    @BeforeEach
    void setUp() {
        chatModel = mock(ChatModel.class);
        chatClientService = new ChatClientService(ChatClient.builder(chatModel), JsonMapper.builder().build());
    }

    //정상 응답: OpenAiChatModel은 거부가 없을 때도 refusal 메타데이터를 빈 문자열로 채운다
    private void AI_응답(String json) {
        Generation generation = new Generation(new AssistantMessage(json),
                ChatGenerationMetadata.builder().metadata("refusal", "").build());
        given(chatModel.call(any(Prompt.class))).willReturn(new ChatResponse(List.of(generation)));
    }

    //OpenAI refusal: 본문 없이 refusal 메타데이터에 거부 사유가 온다
    private void AI_거부(String reason) {
        Generation generation = new Generation(new AssistantMessage(""),
                ChatGenerationMetadata.builder().metadata("refusal", reason).build());
        given(chatModel.call(any(Prompt.class))).willReturn(new ChatResponse(List.of(generation)));
    }

    private static final String OK_응답 = """
            {"status":"OK","word":"run","useword":"ran","meaning":"달리다",
             "example":"She ran to the station.","translation":"그녀는 역으로 달려갔다."}
            """;

    // ===== Structured Outputs 설정 =====

    @Test
    void 요청에_strict_JSON_Schema_응답_형식을_지정한다() {
        AI_응답(OK_응답);

        chatClientService.getResponseEX(request);

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chatModel).call(prompt.capture());
        assertThat(prompt.getValue().getOptions()).isInstanceOf(OpenAiChatOptions.class);
        ResponseFormat format = ((OpenAiChatOptions) prompt.getValue().getOptions()).getResponseFormat();
        assertThat(format.getType()).isEqualTo(ResponseFormat.Type.JSON_SCHEMA);
        assertThat(format.getJsonSchema().getStrict()).isTrue();
        // status enum이 스키마에 들어 있어야 모델이 거절을 표현할 수 있다
        assertThat(format.getJsonSchema().getSchema().toString())
                .contains("status", "OK", "WORD_NOT_FOUND", "MEANING_MISMATCH");
    }

    // ===== status=OK =====

    @Test
    void OK면_DTO로_변환하고_word는_기본형_useword는_실제_형태다() {
        AI_응답(OK_응답);

        WordResponseDTO result = chatClientService.getResponseEX(request);

        assertThat(result.getWord()).isEqualTo("run");
        assertThat(result.getUseword()).isEqualTo("ran");
        assertThat(result.getMeaning()).isEqualTo("달리다");
        assertThat(result.getExample()).isEqualTo("She ran to the station.");
        assertThat(result.getTranslation()).isEqualTo("그녀는 역으로 달려갔다.");
        assertThat(result.getLang()).isEqualTo("English");
    }

    @Test
    void topic은_사용자가_보낸_값을_쓴다() {
        AI_응답(OK_응답);

        WordResponseDTO result = chatClientService.getResponseEX(request);

        assertThat(result.getTopic()).isEqualTo("운동");
    }

    @Test
    void 사용자가_topic을_안_보냈으면_topic은_null이다() {
        AI_응답(OK_응답);

        WordResponseDTO result = chatClientService.getResponseEX(new WordSearchRequestDTO("ran", "English", null, null));

        assertThat(result.getTopic()).isNull();
    }

    @Test
    void OK인데_example이_null이면_AI_실패로_처리한다() {
        AI_응답("""
                {"status":"OK","word":"run","useword":"ran","meaning":"달리다","example":null,"translation":null}
                """);

        assertThatThrownBy(() -> chatClientService.getResponseEX(request))
                .isInstanceOf(AIUnavailableException.class);
    }

    @Test
    void OK인데_example이_빈_문자열이면_AI_실패로_처리한다() {
        AI_응답("""
                {"status":"OK","word":"run","useword":"ran","meaning":"달리다","example":"  ","translation":""}
                """);

        assertThatThrownBy(() -> chatClientService.getResponseEX(request))
                .isInstanceOf(AIUnavailableException.class);
    }

    // ===== 모델 거절 =====

    @Test
    void WORD_NOT_FOUND면_422_예외를_던진다() {
        AI_응답("""
                {"status":"WORD_NOT_FOUND","word":null,"useword":null,"meaning":null,"example":null,"translation":null}
                """);

        assertThatThrownBy(() -> chatClientService.getResponseEX(request))
                .isInstanceOf(WordRejectedException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.WORD_NOT_FOUND);
    }

    @Test
    void MEANING_MISMATCH면_422_예외를_던진다() {
        AI_응답("""
                {"status":"MEANING_MISMATCH","word":null,"useword":null,"meaning":null,"example":null,"translation":null}
                """);

        assertThatThrownBy(() -> chatClientService.getResponseEX(request))
                .isInstanceOf(WordRejectedException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.MEANING_MISMATCH);
    }

    @Test
    void OpenAI가_refusal로_거부하면_CONTENT_REJECTED를_던진다() {
        AI_거부("I can't help with that.");

        assertThatThrownBy(() -> chatClientService.getResponseEX(request))
                .isInstanceOf(WordRejectedException.class)
                .extracting("errorCode").isEqualTo(ErrorCode.CONTENT_REJECTED);
    }

    // ===== AI 실패 (503) =====

    @Test
    void 응답이_JSON이_아니면_AI_실패로_처리한다() {
        AI_응답("죄송합니다, 예문을 만들 수 없습니다.");

        assertThatThrownBy(() -> chatClientService.getResponseEX(request))
                .isInstanceOf(AIUnavailableException.class)
                .cause().isNotNull();
    }

    @Test
    void OpenAI_호출이_실패하면_원인을_담아_AI_실패로_처리한다() {
        RuntimeException original = new RuntimeException("HTTP 500 - 서버 오류");
        given(chatModel.call(any(Prompt.class))).willThrow(original);

        assertThatThrownBy(() -> chatClientService.getResponseEX(request))
                .isInstanceOf(AIUnavailableException.class)
                .hasCause(original);
    }

    // ===== 프롬프트 조립 (createContent) =====
    // 형식 계약: 값이 있는 항목만 "Meaning: ...", "Topic: ..." 줄로 넣는다

    @Test
    void meaning과_topic이_없으면_그_줄을_넣지_않고_null이라는_글자도_없다() {
        String content = chatClientService.createContent("apple", "English", null, null);

        assertThat(content).contains("apple", "English");
        assertThat(content).doesNotContain("Meaning:", "Topic:", "null");
    }

    @Test
    void meaning만_있으면_meaning_줄만_넣는다() {
        String content = chatClientService.createContent("apple", "English", "사과", null);

        assertThat(content).contains("Meaning: 사과");
        assertThat(content).doesNotContain("Topic:", "null");
    }

    @Test
    void meaning과_topic이_모두_있으면_두_줄을_넣는다() {
        String content = chatClientService.createContent("apple", "English", "사과", "과일");

        assertThat(content).contains("Meaning: 사과", "Topic: 과일");
    }
}
