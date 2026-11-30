package wordbook.backend.domain.word.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record WordSearchRequestDTO(

        @NotBlank(message = "단어를 입력해 주세요.")
        @Pattern(regexp = "^[A-Za-z]+(?:[ '-][A-Za-z]+)*$", message = "영어 알파벳으로 입력해 주세요.")
        @Size(max = 50, message = "50자 이하로 입력해 주세요.")
        String keyword,
        @Pattern(regexp = "^English$", message = "지원하지 않는 언어입니다.")
        @NotBlank(message = "언어를 선택해 주세요.")
        String lang,

        @Size(max = 100, message = "100자 이하로 입력해 주세요.")
        String meaning,

        @Size(max = 100, message = "100자 이하로 입력해 주세요.")
        String topic
) {
        public WordSearchRequestDTO {
                if (keyword != null) keyword = keyword.trim().replaceAll("\\s+", " ");
                if ("English".equalsIgnoreCase(lang)) lang = "English";
        }
};