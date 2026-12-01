package no.rutebanken.marduk.routes.uttu;

import no.rutebanken.marduk.Constants;
import no.rutebanken.marduk.MardukRouteBuilderIntegrationTestBase;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.utils.constants.MessageConstants;
import org.apache.camel.EndpointInject;
import org.apache.camel.Exchange;
import org.apache.camel.Produce;
import org.apache.camel.ProducerTemplate;
import org.apache.camel.builder.AdviceWith;
import org.apache.camel.component.mock.MockEndpoint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_UPDATE_STATUS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

class UttuPollJobStatusRouteTest extends MardukRouteBuilderIntegrationTestBase {

    @EndpointInject("mock:destination")
    protected MockEndpoint destination;

    @EndpointInject("mock:pollStatusQueue")
    protected MockEndpoint pollStatusQueue;

    @EndpointInject("mock:updateStatus")
    protected MockEndpoint updateStatus;

    @Produce("direct:uttuCheckJobStatus")
    protected ProducerTemplate checkJobStatusTemplate;

    @Produce("direct:handleGtfsFlexImportERROR")
    protected ProducerTemplate handleErrorTemplate;

    @BeforeEach
    void beforeEach() throws Exception {
        when(providerRepository.getProvider(2L)).thenReturn(providers.getFirst());
        AdviceWith.adviceWith(context, "uttu-reschedule-job",
                a -> a.interceptSendToEndpoint("jms:queue:UttuPollStatusQueue").skipSendToOriginalEndpoint().to("mock:pollStatusQueue"));
        AdviceWith.adviceWith(context, "handle-gtfs-flex-uttu-import-error",
                a -> a.interceptSendToEndpoint(ROUTE_UPDATE_STATUS).skipSendToOriginalEndpoint().to("mock:updateStatus"));
        context.start();
    }

    @Test
    void unreachableUttuIsPolledAgain() throws Exception {
        pollStatusQueue.expectedMessageCount(1);
        destination.expectedMessageCount(0);

        checkJobStatusTemplate.sendBodyAndHeaders("", headers());

        pollStatusQueue.assertIsSatisfied();
        destination.assertIsSatisfied(100);
        assertThat(pollStatusQueue.getExchanges().getFirst().getIn().getHeader(Constants.UTTU_UNREACHABLE_COUNTER)).isEqualTo(1);
    }

    @Test
    void uttuUnreachableTooManyTimesFailsTheGtfsFlexImport() throws Exception {
        destination.expectedMessageCount(1);
        pollStatusQueue.expectedMessageCount(0);
        Map<String, Object> headers = headers();
        headers.put(Constants.UTTU_UNREACHABLE_COUNTER, 10);

        checkJobStatusTemplate.sendBodyAndHeaders("", headers);

        destination.assertIsSatisfied();
        pollStatusQueue.assertIsSatisfied(100);
        Exchange exchange = destination.getExchanges().getFirst();
        assertThat(exchange.getIn().getHeader(Constants.UTTU_IMPORT_STATUS)).isEqualTo("FAILED");
        assertThat(exchange.getIn().getHeader(Constants.UTTU_IMPORT_ERROR)).isEqualTo(MessageConstants.UTTU_UNREACHABLE);
    }

    @Test
    void failedGtfsFlexImportEventHasTheCauseOfTheFailure() throws Exception {
        updateStatus.expectedMessageCount(1);
        Map<String, Object> headers = headers();
        headers.put(Constants.UTTU_IMPORT_ERROR, MessageConstants.UTTU_UNREACHABLE);

        handleErrorTemplate.sendBodyAndHeaders("", headers);

        updateStatus.assertIsSatisfied();
        JobEvent event = JobEvent.fromString(updateStatus.getExchanges().getFirst().getIn().getBody(String.class));
        assertThat(event.action).isEqualTo(JobEvent.TimetableAction.IMPORT_UTTU.name());
        assertThat(event.state).isEqualTo(JobEvent.State.FAILED);
        assertThat(event.description).isEqualTo(MessageConstants.UTTU_UNREACHABLE);
    }

    private static Map<String, Object> headers() {
        Map<String, Object> headers = new HashMap<>();
        headers.put(Constants.PROVIDER_ID, "2");
        headers.put(Constants.FILE_NAME, "gtfs.zip");
        headers.put(Constants.CORRELATION_ID, "corr_id");
        headers.put(Constants.JOB_STATUS_ROUTING_DESTINATION, "mock:destination");
        headers.put(Constants.JOB_STATUS_JOB_TYPE, JobEvent.TimetableAction.IMPORT_UTTU.name());
        return headers;
    }
}
