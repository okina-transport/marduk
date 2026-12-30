package no.rutebanken.marduk.services;

import no.rutebanken.marduk.domain.ExportStatusDto;
import no.rutebanken.marduk.domain.ExportToConsumerStatusDto;
import org.apache.camel.ProducerTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import static no.rutebanken.marduk.routes.kafka.KafkaRouteBuilder.ROUTE_SEND_EXPORT_STATUS_TO_CONSUMER_TO_KAFKA;
import static no.rutebanken.marduk.routes.kafka.KafkaRouteBuilder.ROUTE_SEND_EXPORT_STATUS_TO_KAFKA;

@Component
public class KafkaService {

    private static final Logger log = LoggerFactory.getLogger(KafkaService.class);

    private final ProducerTemplate producerTemplate;

    public KafkaService(ProducerTemplate producerTemplate) {
        this.producerTemplate = producerTemplate;
    }

    public void sendExportStatusToKafka(ExportStatusDto dto) {
        send(ROUTE_SEND_EXPORT_STATUS_TO_KAFKA, dto);
    }

    public void sendExportToConsumerStatusToKafka(ExportToConsumerStatusDto dto) {
        send(ROUTE_SEND_EXPORT_STATUS_TO_CONSUMER_TO_KAFKA, dto);
    }

    /**
     * Status messages are only informative: a failure must never interrupt the export or its upload to consumers
     */
    private void send(String route, Object dto) {
        try {
            producerTemplate.sendBody(route, dto);
        } catch (Exception e) {
            log.error("Error while sending status to {}", route, e);
        }
    }

}
