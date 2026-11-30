package wordbook.backend.api;

import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.ResponseFormat;

@Getter
@Setter
@AllArgsConstructor
@NoArgsConstructor
public class ApiResponseDTO {

    public enum Status { OK, WORD_NOT_FOUND, MEANING_MISMATCH }
    private Status status;
    private String meaning;
    private String example;
    private String word;
    private String translation;
    private String useword;

}
