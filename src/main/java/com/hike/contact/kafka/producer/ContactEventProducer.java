package com.hike.contact.kafka.producer;

import com.hike.contact.config.AppProperties;
import com.hike.contact.kafka.event.ContactEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ContactEventProducer {

    private final KafkaTemplate<String, ContactEvent> kafkaTemplate;
    private final AppProperties appProperties;

    public void publishContactEvent(String apiDomain, ContactEvent event) {
        String topic = appProperties.getKafka().getTopic().getContactEvents();
        String key = apiDomain + ":" + event.getUserId();
        log.debug("Publishing contact event to topic '{}': type={}, userId={}, contactUserId={}",
                topic, event.getType(), event.getUserId(), event.getContactUserId());
        kafkaTemplate.send(topic, key, event);
    }
}
