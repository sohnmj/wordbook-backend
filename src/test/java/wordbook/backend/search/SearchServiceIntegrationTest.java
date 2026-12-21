package wordbook.backend.search;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mysql.MySQLContainer;
import wordbook.backend.api.service.ApiService;
import wordbook.backend.domain.user.entity.UserEntity;
import wordbook.backend.domain.user.entity.UserRoleType;
import wordbook.backend.domain.user.repository.UserRepository;
import wordbook.backend.domain.word.dto.WordResponseDTO;
import wordbook.backend.domain.word.dto.WordSearchRequestDTO;
import wordbook.backend.domain.word.repository.WordRepository;
import wordbook.backend.error.ErrorCode;
import wordbook.backend.error.api.AIUnavailableException;
import wordbook.backend.error.api.RequestInProgressException;
import wordbook.backend.error.api.UsageExhaustedException;
import wordbook.backend.error.api.WordRejectedException;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

//실제 MySQL·Redis로 과금 보호(선차감·환불·멱등성 키)를 검증한다. Docker가 켜져 있어야 한다.
//컨테이너는 테스트가 띄우고 지우므로 로컬 DB·Redis는 건드리지 않는다. OpenAI(ApiService)는 mock이라 과금도 없다.
@Testcontainers
@SpringBootTest(properties = {
        "spring.ai.openai.api-key=test",
        "spring.mail.username=test",
        "spring.mail.password=test",
        "spring.security.oauth2.client.registration.google.client-id=test",
        "spring.security.oauth2.client.registration.google.client-secret=test",
        "spring.security.oauth2.client.registration.google.redirect-uri=http://localhost/test",
        "jwt.secret=test-secret-test-secret-test-secret-test-secret-test-secret-test-secret",
        "app.oauth2.redirect-client-url=http://localhost/test"
})
class SearchServiceIntegrationTest {
    private static final String USER = "tester";
    private static final int 동시_요청_수 = 10;

    @Container
    @ServiceConnection
    static MySQLContainer mysql = new MySQLContainer("mysql:8.0");

    @Container
    @ServiceConnection(name = "redis")
    static GenericContainer<?> redis = new GenericContainer<>("redis:alpine").withExposedPorts(6379);

    @Autowired
    private SearchService searchService;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private WordRepository wordRepository;
    @MockitoBean
    private ApiService apiService;

    private final WordSearchRequestDTO request = new WordSearchRequestDTO("apple", "English", null, null);

    @BeforeEach
    @AfterEach
    void 데이터_비우기() {
        wordRepository.deleteAll();
        userRepository.deleteAll();
    }

    // ===== 준비 =====

    private void 사용자_생성(int usage) {
        userRepository.save(UserEntity.builder()
                .username(USER).password("pw").isSocial(false).role(UserRoleType.USER).usage(usage).build());
    }

    private int 잔량() {
        return userRepository.findByUsername(USER).orElseThrow().getUsage();
    }

    private static String 새_키() {
        return UUID.randomUUID().toString();
    }

    //호출할 때마다 새 객체를 준다. createWord가 받은 DTO에 위치를 써넣기 때문이다
    private static WordResponseDTO AI_결과() {
        return WordResponseDTO.builder().word("apple").useword("apple").meaning("사과").lang("English")
                .example("I ate an apple.").translation("나는 사과를 먹었다.").build();
    }

    //모든 요청을 같은 순간에 출발시키고, 요청마다 성공 응답 또는 예외를 돌려준다
    private List<Object> 동시에_실행(List<Callable<Object>> requests) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(requests.size());
        CyclicBarrier 출발선 = new CyclicBarrier(requests.size());
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> call : requests) {
                futures.add(pool.submit(() -> {
                    출발선.await(10, TimeUnit.SECONDS);
                    try {
                        return call.call();
                    } catch (RuntimeException ex) {
                        return ex;
                    }
                }));
            }
            List<Object> results = new ArrayList<>();
            for (Future<Object> future : futures) {
                results.add(future.get(30, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    // ===== 멱등성 키 =====

    @Test
    void 같은_키로_두_번_요청하면_같은_응답을_주고_한_번만_차감한다() {
        사용자_생성(5);
        given(apiService.getResponseEX(any())).willAnswer(call -> AI_결과());
        String key = 새_키();

        WordResponseDTO first = searchService.search(USER, key, request);
        WordResponseDTO second = searchService.search(USER, key, request);

        assertThat(second).isEqualTo(first);
        assertThat(잔량()).isEqualTo(4);
        assertThat(wordRepository.count()).isEqualTo(1);
        verify(apiService, times(1)).getResponseEX(any());
    }

    @Test
    void 같은_키로_동시에_요청하면_하나만_처리하고_나머지는_처리_중으로_거절한다() throws Exception {
        사용자_생성(동시_요청_수);
        // 나머지 요청이 모두 끝날 때까지 AI 응답을 늦춰, 전부 "처리 중"일 때 도착하게 한다
        CountDownLatch 나머지_종료 = new CountDownLatch(동시_요청_수 - 1);
        given(apiService.getResponseEX(any())).willAnswer(call -> {
            나머지_종료.await(10, TimeUnit.SECONDS);
            return AI_결과();
        });
        String key = 새_키();
        List<Callable<Object>> requests = new ArrayList<>();
        for (int i = 0; i < 동시_요청_수; i++) {
            requests.add(() -> {
                try {
                    return searchService.search(USER, key, request);
                } finally {
                    나머지_종료.countDown();
                }
            });
        }

        List<Object> results = 동시에_실행(requests);

        assertThat(results).filteredOn(WordResponseDTO.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(RequestInProgressException.class::isInstance).hasSize(동시_요청_수 - 1);
        assertThat(잔량()).isEqualTo(동시_요청_수 - 1);
        assertThat(wordRepository.count()).isEqualTo(1);
        verify(apiService, times(1)).getResponseEX(any());
    }

    // ===== 선차감 =====

    @Test
    void 잔량이_1이면_다른_키로_동시에_요청해도_AI를_한_번만_호출한다() throws Exception {
        사용자_생성(1);
        given(apiService.getResponseEX(any())).willAnswer(call -> AI_결과());
        List<Callable<Object>> requests = new ArrayList<>();
        for (int i = 0; i < 동시_요청_수; i++) {
            requests.add(() -> searchService.search(USER, 새_키(), request));
        }

        List<Object> results = 동시에_실행(requests);

        assertThat(results).filteredOn(WordResponseDTO.class::isInstance).hasSize(1);
        assertThat(results).filteredOn(UsageExhaustedException.class::isInstance).hasSize(동시_요청_수 - 1);
        assertThat(잔량()).isZero();
        verify(apiService, times(1)).getResponseEX(any());
    }

    // ===== 실패와 거절 =====

    @Test
    void AI가_실패하면_환불하고_같은_키로_다시_처리할_수_있다() {
        사용자_생성(5);
        given(apiService.getResponseEX(any()))
                .willThrow(new AIUnavailableException(new RuntimeException("HTTP 500")))
                .willAnswer(call -> AI_결과());
        String key = 새_키();

        assertThatThrownBy(() -> searchService.search(USER, key, request)).isInstanceOf(AIUnavailableException.class);
        assertThat(잔량()).isEqualTo(5);

        searchService.search(USER, key, request);
        assertThat(잔량()).isEqualTo(4);
    }

    @Test
    void 모델이_거절하면_차감을_유지하고_같은_키에는_AI_호출_없이_같은_거절을_준다() {
        사용자_생성(5);
        given(apiService.getResponseEX(any())).willThrow(new WordRejectedException(ErrorCode.WORD_NOT_FOUND));
        String key = 새_키();

        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> searchService.search(USER, key, request))
                    .isInstanceOf(WordRejectedException.class)
                    .extracting("errorCode").isEqualTo(ErrorCode.WORD_NOT_FOUND);
        }

        assertThat(잔량()).isEqualTo(4);
        assertThat(wordRepository.count()).isZero();
        verify(apiService, times(1)).getResponseEX(any());
    }
}
