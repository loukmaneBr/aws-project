package com.aulara.notification.repository;

import com.aulara.notification.domain.NotificationPreferences;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface NotificationPreferencesRepository extends MongoRepository<NotificationPreferences, Long> {
}
