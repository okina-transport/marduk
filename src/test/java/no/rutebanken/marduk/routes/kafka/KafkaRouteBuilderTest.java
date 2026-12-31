package no.rutebanken.marduk.routes.kafka;

import no.rutebanken.marduk.config.KafkaConfig;
import no.rutebanken.marduk.domain.ConsumerType;
import no.rutebanken.marduk.domain.ExportStatusDto;
import no.rutebanken.marduk.domain.ExportToConsumerStatusDto;
import no.rutebanken.marduk.domain.ExportType;
import no.rutebanken.marduk.services.KafkaService;
import org.apache.camel.CamelContext;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.RouteBuilder;
import org.apache.camel.impl.DefaultCamelContext;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static no.rutebanken.marduk.routes.kafka.KafkaRouteBuilder.ROUTE_SEND_EXPORT_STATUS_TO_CONSUMER_TO_KAFKA;
import static no.rutebanken.marduk.routes.kafka.KafkaRouteBuilder.ROUTE_SEND_EXPORT_STATUS_TO_KAFKA;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class KafkaRouteBuilderTest {

    /** Above the default capacity (1000) of Camel in-memory queues */
    private static final int MESSAGE_COUNT = 1100;

    private static final ExportStatusDto EXPORT_STATUS =
            new ExportStatusDto(ExportType.GTFS, true, Set.of("operator"));
    private static final ExportToConsumerStatusDto CONSUMER_STATUS =
            new ExportToConsumerStatusDto(ConsumerType.PIGMA, ExportType.GTFS, true, Set.of("operator"));

    @Test
    void disabledKafkaRoutesNeverFillUp() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new KafkaRouteBuilder(new KafkaConfig(false, false, "", "", "", "")));
            context.start();
            ProducerTemplate template = context.createProducerTemplate();

            assertDoesNotThrow(() -> {
                for (int i = 0; i < MESSAGE_COUNT; i++) {
                    template.sendBody(ROUTE_SEND_EXPORT_STATUS_TO_KAFKA, EXPORT_STATUS);
                    template.sendBody(ROUTE_SEND_EXPORT_STATUS_TO_CONSUMER_TO_KAFKA, CONSUMER_STATUS);
                }
            });
        }
    }

    @Test
    void statusSendingFailureIsNotPropagated() throws Exception {
        try (CamelContext context = new DefaultCamelContext()) {
            context.addRoutes(new RouteBuilder() {
                @Override
                public void configure() {
                    from(ROUTE_SEND_EXPORT_STATUS_TO_KAFKA).throwException(new IllegalStateException("Queue full"));
                    from(ROUTE_SEND_EXPORT_STATUS_TO_CONSUMER_TO_KAFKA).throwException(new IllegalStateException("Queue full"));
                }
            });
            context.start();
            KafkaService kafkaService = new KafkaService(context.createProducerTemplate());

            assertDoesNotThrow(() -> kafkaService.sendExportStatusToKafka(EXPORT_STATUS));
            assertDoesNotThrow(() -> kafkaService.sendExportToConsumerStatusToKafka(CONSUMER_STATUS));
        }
    }
}
