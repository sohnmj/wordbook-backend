package wordbook.backend.config;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import wordbook.backend.redis.RedisService;

@Component
public class UsageScheduler {
    private final RedisService redisService;
    public UsageScheduler(RedisService redisService) {
        this.redisService=redisService;
    }
    @Scheduled(cron="0 0 10 * * *")
    public void addUsage() {
        redisService.resetGlobalApiLimit();
    }
}
