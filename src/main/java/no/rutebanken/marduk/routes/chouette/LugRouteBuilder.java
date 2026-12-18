package no.rutebanken.marduk.routes.chouette;

import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.utils.PollJobStatusRoute;
import no.rutebanken.marduk.routes.BaseRouteBuilder;
import no.rutebanken.marduk.routes.chouette.json.Status;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import static no.rutebanken.marduk.Constants.*;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_UPDATE_STATUS;

@Component
public class LugRouteBuilder extends BaseRouteBuilder {


    private int maxConsumers = 5;

    @Autowired
    PollJobStatusRoute pollJobStatusRoute;


    @Autowired
    private ExportTemplateStatusUpdater exportTemplateStatusUpdater;

    @Override
    public void configure() throws Exception {
        from("jms:queue:PostProcessCompleted?transacted=true&maxConcurrentConsumers=" + maxConsumers)
                .choice()
                .when(header(POST_PROCESS_FAILED).isNotNull())
                    .to("direct:postProcessFailed")
                .otherwise()
                    .to("direct:postProcessSucceeded")
                .end()
                .routeId("post-process-completed");

        from("direct:lugUnavailable")
                .setHeader(POST_PROCESS_FAILED, constant(true))
                .setHeader(POST_PROCESS_ERROR_MESSAGE, constant("Le service de post-traitement est indisponible : le post-traitement n'a pas pu être appliqué"))
                .to("direct:postProcessFailed")
                .routeId("post-process-lug-unavailable");

        from("direct:postProcessFailed")
                .log(LoggingLevel.ERROR, "PostProcess ${header." + POST_PROCESS + "} failed : ${header." + POST_PROCESS_ERROR_MESSAGE + "}")
                .process(e -> exportTemplateStatusUpdater.update(e, Status.FAILED))
                .choice()
                    .when(header(EXPORT_FROM_TIAMAT).isEqualTo(true))
                        .wireTap("direct:setLugFailed")
                .end()
                .process(e -> JobEvent.providerJobBuilder(e).timetableAction(JobEvent.TimetableAction.EXPORT_TO_CONSUMER)
                        .type(e.getIn().getHeader(POST_PROCESS_EXPORT_TYPE, String.class))
                        .state(JobEvent.State.FAILED).lugStatus(Status.FAILED).build())
                .to(ROUTE_UPDATE_STATUS)
                .process(e -> JobEvent.providerJobBuilder(e).timetableAction(getExportAction(e)).state(JobEvent.State.FAILED)
                        .lugStatus(Status.FAILED)
                        .type(e.getIn().getHeader(POST_PROCESS_EXPORT_TYPE, String.class))
                        .description(e.getIn().getHeader(POST_PROCESS_ERROR_MESSAGE, String.class)).build())
                .to(ROUTE_UPDATE_STATUS)
                .routeId("post-process-failed");

        from("direct:postProcessSucceeded")
                .log(LoggingLevel.INFO, "PostProcess completed")
                .process(e -> {
                    Object netexGlobalRaw = e.getIn().getHeader(NETEX_EXPORT_GLOBAL);
                    Object simulationExpRaw = e.getIn().getHeader(IS_SIMULATION_EXPORT);

                    e.getIn().setHeader(NETEX_EXPORT_GLOBAL, pollJobStatusRoute.convertToBoolean(netexGlobalRaw));
                    e.getIn().setHeader(IS_SIMULATION_EXPORT, pollJobStatusRoute.convertToBoolean(simulationExpRaw));

                    JobEvent.Builder event = JobEvent.providerJobBuilder(e);
                    if (e.getIn().getHeader(POST_PROCESS, String.class) != null) {
                        event.lugStatus(Status.FINISHED);
                    }
                    event.timetableAction(JobEvent.TimetableAction.EXPORT_TO_CONSUMER)
                            .state(JobEvent.State.OK)
                            .build();
                })
                .to(ROUTE_UPDATE_STATUS)
                .choice()
                .when(header(JOB_STATUS_JOB_TYPE).isEqualTo("EXPORT_NETEX"))
                    .to("direct:processNetexExportResultEnd")
                .when(header(EXPORT_FROM_TIAMAT).isEqualTo(true))
                    .to("direct:processTiamatExportEnd")
                .otherwise()
                    .to("direct:terminateChouettePostProcess")
                .end()
                .process(e -> exportTemplateStatusUpdater.update(e, Status.FINISHED))
                .routeId("post-process-succeeded");
    }

    private JobEvent.TimetableAction getExportAction(Exchange e) {
        String jobType = e.getIn().getHeader(JOB_STATUS_JOB_TYPE, String.class);
        return JobEvent.TimetableAction.EXPORT_NETEX.name().equals(jobType) ? JobEvent.TimetableAction.EXPORT_NETEX : JobEvent.TimetableAction.EXPORT;
    }
}
