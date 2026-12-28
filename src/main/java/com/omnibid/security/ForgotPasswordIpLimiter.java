package com.omnibid.security;

import com.omnibid.common.BusinessException;
import com.omnibid.common.ErrorCode;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

@Component
public class ForgotPasswordIpLimiter {

    private static final int MAX_REQUESTS_PER_WINDOW = 10;
    private static final Duration WINDOW = Duration.ofMinutes(15);
    private static final int MAX_ENTRIES = 50_000;
    private static final int CLEANUP_STRIDE = 128;

    private final Clock clock;
    private final ReentrantLock lock = new ReentrantLock();
    private final LinkedHashMap<String, WindowCounter> counters;
    private int writeOps = 0;

    private record WindowCounter(int count, Instant windowEnd) {
        boolean isExpired(Instant now) {
            return !now.isBefore(windowEnd);
        }
    }

    public ForgotPasswordIpLimiter(Clock clock) {
        this.clock = clock;
        this.counters = new LinkedHashMap<>(256, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, WindowCounter> eldest) {
                return size() > MAX_ENTRIES;
            }
        };
    }

    public void checkAndRecord(String ip) {
        String key = ip == null ? "" : ip.trim();
        Instant now = clock.instant();

        lock.lock();
        try {
            if (++writeOps >= CLEANUP_STRIDE || counters.size() >= MAX_ENTRIES) {
                writeOps = 0;
                evictExpiredLocked(now);
            }

            WindowCounter existing = counters.get(key);
            if (existing == null || existing.isExpired(now)) {
                counters.put(key, new WindowCounter(1, now.plus(WINDOW)));
                return;
            }

            if (existing.count() >= MAX_REQUESTS_PER_WINDOW) {
                long retryAfter = Math.max(1L, Duration.between(now, existing.windowEnd()).toSeconds());
                throw new BusinessException(
                        ErrorCode.TOO_MANY_REQUESTS,
                        "Quá nhiều yêu cầu đặt lại mật khẩu từ địa chỉ này. Vui lòng thử lại sau.",
                        Map.of("retryAfterSeconds", retryAfter)
                );
            }

            counters.put(key, new WindowCounter(existing.count() + 1, existing.windowEnd()));
        } finally {
            lock.unlock();
        }
    }

    public void clear() {
        lock.lock();
        try {
            counters.clear();
            writeOps = 0;
        } finally {
            lock.unlock();
        }
    }

    private void evictExpiredLocked(Instant now) {
        Iterator<Map.Entry<String, WindowCounter>> it = counters.entrySet().iterator();
        while (it.hasNext()) {
            if (it.next().getValue().isExpired(now)) {
                it.remove();
            }
        }
    }
}
