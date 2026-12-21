package wordbook.backend.domain.word.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import wordbook.backend.domain.user.service.UserService;
import wordbook.backend.domain.word.dto.WordResponseDTO;
import wordbook.backend.domain.word.repository.WordRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

//예문 하이라이트 위치(startIndex·lastIndex, lastIndex는 마지막 글자 포함) 계산을 검증한다.
//useword → word 순으로, 대소문자를 무시하고 단어 단위로 찾는다. 못 찾으면 -1 / -1.
@ExtendWith(MockitoExtension.class)
class WordServiceIndexTest {

    @Mock
    private WordRepository wordRepository;
    @Mock
    private UserService userService;

    private WordService wordService;

    @BeforeEach
    void setUp() {
        wordService = new WordService(wordRepository, userService);
    }

    private WordResponseDTO 위치_계산(String example, String useword, String word) {
        WordResponseDTO dto = WordResponseDTO.builder().example(example).useword(useword).word(word).build();
        wordService.getIndexFromExample(dto);
        return dto;
    }

    private void 하이라이트_없음(WordResponseDTO dto) {
        assertThat(dto.getStartIndex()).isEqualTo(-1);
        assertThat(dto.getLastIndex()).isEqualTo(-1);
    }

    // ===== 찾는 경우 =====

    @Test
    void useword가_예문에_그대로_있으면_그_위치를_쓴다() {
        WordResponseDTO dto = 위치_계산("I ate an apple.", "apple", "apple");

        assertThat(dto.getStartIndex()).isEqualTo(9);
        assertThat(dto.getLastIndex()).isEqualTo(13);
    }

    @Test
    void 대소문자만_다르면_찾고_useword를_예문_속_표기로_바꾼다() {
        WordResponseDTO dto = 위치_계산("Apples are sweet.", "apples", "apple");

        assertThat(dto.getStartIndex()).isEqualTo(0);
        assertThat(dto.getLastIndex()).isEqualTo(5);
        assertThat(dto.getUseword()).isEqualTo("Apples");
    }

    @Test
    void useword와_word가_모두_예문에_있으면_useword를_찾는다() {
        // word인 run이 앞에 있어도 실제로 쓰인 형태인 ran을 강조해야 한다
        WordResponseDTO dto = 위치_계산("I run daily, and I ran today.", "ran", "run");

        assertThat(dto.getStartIndex()).isEqualTo(19);
        assertThat(dto.getLastIndex()).isEqualTo(21);
        assertThat(dto.getUseword()).isEqualTo("ran");
    }

    @Test
    void useword가_null이면_word로_찾는다() {
        WordResponseDTO dto = 위치_계산("I ate an apple.", null, "apple");

        assertThat(dto.getStartIndex()).isEqualTo(9);
        assertThat(dto.getLastIndex()).isEqualTo(13);
        assertThat(dto.getUseword()).isEqualTo("apple");
    }

    @Test
    void useword가_예문에_없으면_word로_찾고_useword를_바꾼다() {
        WordResponseDTO dto = 위치_계산("I ate an apple.", "apples", "apple");

        assertThat(dto.getStartIndex()).isEqualTo(9);
        assertThat(dto.getLastIndex()).isEqualTo(13);
        assertThat(dto.getUseword()).isEqualTo("apple");
    }

    @Test
    void useword가_빈_문자열이면_없는_것으로_보고_word로_찾는다() {
        WordResponseDTO dto = 위치_계산("I ate an apple.", "", "apple");

        assertThat(dto.getStartIndex()).isEqualTo(9);
    }

    @Test
    void 다른_단어의_일부는_찾지_않는다() {
        // pineapple 안의 apple이 아니라 뒤의 단어 apple을 찾아야 한다
        WordResponseDTO dto = 위치_계산("I like pineapple and apple.", "apple", "apple");

        assertThat(dto.getStartIndex()).isEqualTo(21);
        assertThat(dto.getLastIndex()).isEqualTo(25);
    }

    @Test
    void 숙어도_찾는다() {
        WordResponseDTO dto = 위치_계산("Never give up on your dream.", "give up", "give up");

        assertThat(dto.getStartIndex()).isEqualTo(6);
        assertThat(dto.getLastIndex()).isEqualTo(12);
    }

    // ===== 못 찾는 경우: 예외 없이 하이라이트 없음 =====

    @Test
    void useword도_word도_예문에_없으면_하이라이트_없음() {
        WordResponseDTO dto = 위치_계산("I ate a banana.", "apples", "apple");

        하이라이트_없음(dto);
    }

    @Test
    void useword와_word가_모두_null이면_하이라이트_없음() {
        assertThatCode(() -> 하이라이트_없음(위치_계산("I ate an apple.", null, null)))
                .doesNotThrowAnyException();
    }

    @Test
    void useword가_빈_문자열이고_word도_없으면_하이라이트_없음() {
        // 빈 문자열은 indexOf가 0을 돌려주므로 그대로 쓰면 엉뚱한 하이라이트가 된다
        하이라이트_없음(위치_계산("I ate an apple.", "", null));
    }

    @Test
    void example이_null이어도_예외_없이_하이라이트_없음() {
        assertThatCode(() -> 하이라이트_없음(위치_계산(null, "apple", "apple")))
                .doesNotThrowAnyException();
    }
}
