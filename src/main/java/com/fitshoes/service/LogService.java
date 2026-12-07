package com.fitshoes.service;

import com.fitshoes.entity.LogEntry;
import com.fitshoes.repository.LogEntryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Slf4j
public class LogService {

    private final LogEntryRepository repo;

    /** Ghi trong transaction riêng để log vẫn được lưu kể cả khi nghiệp vụ gọi nó bị rollback. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void log(String type, String action, String userEmail, String metadata) {
        try {
            LogEntry e = new LogEntry();
            e.setType(type);
            e.setAction(truncate(action, 100));
            e.setUserEmail(truncate(userEmail, 150));
            e.setMetadata(truncate(metadata, 2000));
            repo.save(e);
        } catch (Exception ex) {
            log.warn("Không ghi được log {} {}: {}", type, action, ex.getMessage());
        }
    }

    private static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }
}
