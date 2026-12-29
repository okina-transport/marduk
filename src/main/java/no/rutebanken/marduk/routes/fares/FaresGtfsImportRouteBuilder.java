package no.rutebanken.marduk.routes.fares;

import no.rutebanken.marduk.domain.Provider;
import no.rutebanken.marduk.routes.chouette.AbstractChouetteRouteBuilder;
import no.rutebanken.marduk.routes.file.FileType;
import no.rutebanken.marduk.routes.file.ZipFileUtils;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.routes.status.JobEvent.State;
import no.rutebanken.marduk.routes.status.JobEvent.TimetableAction;
import no.rutebanken.marduk.services.FaresGtfsImportService;
import no.rutebanken.marduk.services.FaresGtfsVersion;
import no.rutebanken.marduk.services.FaresImportJob;
import no.rutebanken.marduk.utils.ImportRouteBuilder;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.Optional;

import static no.rutebanken.marduk.Constants.CHOUETTE_REFERENTIAL;
import static no.rutebanken.marduk.Constants.CORRELATION_ID;
import static no.rutebanken.marduk.Constants.FARES_GTFS_IMPORT_EXPECTED;
import static no.rutebanken.marduk.Constants.FARES_GTFS_IMPORT_FOLDER;
import static no.rutebanken.marduk.Constants.FARES_GTFS_IMPORT_MAX_LOOKUP_RETRIES;
import static no.rutebanken.marduk.Constants.FARES_GTFS_IMPORT_PROVIDER;
import static no.rutebanken.marduk.Constants.FARES_GTFS_IMPORT_STARTED;
import static no.rutebanken.marduk.Constants.FARES_GTFS_IMPORT_UNREACHABLE_COUNTER;
import static no.rutebanken.marduk.Constants.FILE_HANDLE;
import static no.rutebanken.marduk.Constants.FILE_NAME;
import static no.rutebanken.marduk.Constants.FILE_TYPE;
import static no.rutebanken.marduk.Constants.GTFS_FLEX_ONLY;
import static no.rutebanken.marduk.Constants.JOB_ID;
import static no.rutebanken.marduk.Constants.PROVIDER_ID;
import static no.rutebanken.marduk.utils.constants.MessageConstants.FARES_GTFS_IMPORT_NOT_LAUNCHED;
import static no.rutebanken.marduk.utils.constants.MessageConstants.FARES_REFERENTIAL_UNREACHABLE;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.FARES_GTFS_IMPORT_POLL_STATUS_QUEUE;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_ANNOUNCE;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_CANCEL_FULL_FLEX;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_CHECK_JOB_STATUS;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_LAUNCH_FULL_FLEX;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_RESCHEDULE_JOB;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_START_POLLING;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_FARES_GTFS_IMPORT_TRACK_CHOUETTE_IMPORT;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_ANNOUNCE;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_CANCEL_FULL_FLEX;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_CHECK_JOB_STATUS;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_LAUNCH_FULL_FLEX;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_POLL_STATUS;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_RESCHEDULE_JOB;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_START_POLLING;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_ID_FARES_GTFS_IMPORT_TRACK_CHOUETTE_IMPORT;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_UPDATE_STATUS;
import static org.apache.camel.builder.PredicateBuilder.and;
import static org.apache.camel.builder.PredicateBuilder.or;

@Component
public class FaresGtfsImportRouteBuilder extends AbstractChouetteRouteBuilder {

    private static final String STATUS = "faresGtfsImportStatus";
    private static final String NOT_FOUND = "NOT_FOUND";
    private static final String UNREACHABLE = "UNREACHABLE";
    private static final String PROCESSING = "PROCESSING";
    private static final String FINISHED = "FINISHED";
    private static final String FAILED = "FAILED";
    private static final String LAUNCHED = "LAUNCHED";
    private static final String LAUNCH_FAILED = "LAUNCH_FAILED";
    private static final String SKIPPED = "SKIPPED";

    private static final String FARES_JOB_ID = "faresGtfsImportJobId";
    private static final String MESSAGE = "faresGtfsImportMessage";

    private static final int MAX_DESCRIPTION_LENGTH = 255;

    @Value("${chouette.max.retries:3000}")
    private int maxRetries;

    @Value("${chouette.retry.delay:15000}")
    private long retryDelay;

    private final FaresGtfsImportService faresGtfsImportService;

    public FaresGtfsImportRouteBuilder(FaresGtfsImportService faresGtfsImportService) {
        this.faresGtfsImportService = faresGtfsImportService;
    }

    @Override
    public void configure() throws Exception {
        super.configure();

        from(ROUTE_FARES_GTFS_IMPORT_ANNOUNCE)
                .filter(e -> TimetableAction.IMPORT.equals(ImportRouteBuilder.getTimeTableAction(e))
                        && Boolean.TRUE.equals(e.getIn().getHeader(FARES_GTFS_IMPORT_EXPECTED, Boolean.class)))
                    .process(e -> buildFaresImportEvent(e, State.PENDING))
                    .to(ROUTE_UPDATE_STATUS)
                .end()
                .routeId(ROUTE_ID_FARES_GTFS_IMPORT_ANNOUNCE);

        from(ROUTE_FARES_GTFS_IMPORT_CANCEL_FULL_FLEX)
                .filter(e -> Boolean.TRUE.equals(e.getIn().getHeader(GTFS_FLEX_ONLY, Boolean.class))
                        && Boolean.TRUE.equals(e.getIn().getHeader(FARES_GTFS_IMPORT_EXPECTED, Boolean.class)))
                    .setProperty(MESSAGE, constant(FARES_GTFS_IMPORT_NOT_LAUNCHED + " : l'import GTFS Flex est en erreur"))
                    .process(e -> buildFaresImportEvent(e, State.FAILED))
                    .to(ROUTE_UPDATE_STATUS)
                .end()
                .routeId(ROUTE_ID_FARES_GTFS_IMPORT_CANCEL_FULL_FLEX);

        from(ROUTE_FARES_GTFS_IMPORT_TRACK_CHOUETTE_IMPORT)
                .filter(e -> TimetableAction.IMPORT.equals(ImportRouteBuilder.getTimeTableAction(e))
                        && FileType.GTFS.name().equals(e.getIn().getHeader(FILE_TYPE, String.class))
                        && e.getIn().getHeader(JOB_ID) != null
                        && e.getIn().getHeader(CHOUETTE_REFERENTIAL) != null)
                    .process(e -> {
                        e.getIn().setHeader(FARES_GTFS_IMPORT_FOLDER, e.getIn().getHeader(JOB_ID, String.class));
                        e.getIn().setHeader(FARES_GTFS_IMPORT_PROVIDER, e.getIn().getHeader(CHOUETTE_REFERENTIAL, String.class));
                    })
                    .to(ROUTE_FARES_GTFS_IMPORT_START_POLLING)
                .end()
                .routeId(ROUTE_ID_FARES_GTFS_IMPORT_TRACK_CHOUETTE_IMPORT);

        from(ROUTE_FARES_GTFS_IMPORT_LAUNCH_FULL_FLEX)
                .filter(e -> Boolean.TRUE.equals(e.getIn().getHeader(GTFS_FLEX_ONLY, Boolean.class))
                        && TimetableAction.IMPORT.equals(ImportRouteBuilder.getTimeTableAction(e))
                        && Boolean.TRUE.equals(e.getIn().getHeader(FARES_GTFS_IMPORT_EXPECTED, Boolean.class))
                        && e.getIn().getHeader(FILE_HANDLE) != null)
                    .to("direct:getBlob")
                    .process(this::launchFullFlexFaresImport)
                    .choice()
                        .when(exchangeProperty(STATUS).isEqualTo(LAUNCHED))
                            .log(LoggingLevel.INFO, correlation() + "GTFS-Flex only import: fares files sent to the fares referential")
                            .to(ROUTE_FARES_GTFS_IMPORT_START_POLLING)
                        .when(exchangeProperty(STATUS).isEqualTo(LAUNCH_FAILED))
                            .log(LoggingLevel.ERROR, correlation() + "GTFS-Flex only import: error sending the fares files to the fares referential: ${exchangeProperty." + MESSAGE + "}")
                            .process(e -> buildFaresImportEvent(e, State.FAILED))
                            .to(ROUTE_UPDATE_STATUS)
                        .otherwise()
                            .setProperty(MESSAGE, constant(FARES_GTFS_IMPORT_NOT_LAUNCHED + " : fichier GTFS introuvable"))
                            .process(e -> buildFaresImportEvent(e, State.FAILED))
                            .to(ROUTE_UPDATE_STATUS)
                    .end()
                .end()
                .routeId(ROUTE_ID_FARES_GTFS_IMPORT_LAUNCH_FULL_FLEX);

        from(ROUTE_FARES_GTFS_IMPORT_START_POLLING)
                .removeHeader("loopCounter")
                .removeHeader(FARES_GTFS_IMPORT_STARTED)
                .setBody(constant(""))
                .to(FARES_GTFS_IMPORT_POLL_STATUS_QUEUE)
                .routeId(ROUTE_ID_FARES_GTFS_IMPORT_START_POLLING);

        from(FARES_GTFS_IMPORT_POLL_STATUS_QUEUE + "?transacted=true")
                .transacted()
                .validate(header(FARES_GTFS_IMPORT_FOLDER).isNotNull())
                .validate(header(FARES_GTFS_IMPORT_PROVIDER).isNotNull())
                .to(ROUTE_FARES_GTFS_IMPORT_CHECK_JOB_STATUS)
                .routeId(ROUTE_ID_FARES_GTFS_IMPORT_POLL_STATUS);

        from(ROUTE_FARES_GTFS_IMPORT_CHECK_JOB_STATUS)
                .process(e -> e.getIn().setHeader("loopCounter", e.getIn().getHeader("loopCounter", 0, Integer.class) + 1))
                .process(this::checkJobStatus)
                .choice()
                    .when(and(exchangeProperty(STATUS).isEqualTo(NOT_FOUND), header(FARES_GTFS_IMPORT_STARTED).isNull(),
                            header(FARES_GTFS_IMPORT_EXPECTED).isEqualTo(true)))
                        .log(LoggingLevel.WARN, correlation() + "No GTFS fares import job for folder ${header." + FARES_GTFS_IMPORT_FOLDER + "}: the fares files were not imported")
                        .setProperty(MESSAGE, simple(FARES_GTFS_IMPORT_NOT_LAUNCHED + " : aucun import trouvé dans le référentiel tarifaire pour le job ${header." + FARES_GTFS_IMPORT_FOLDER + "}"))
                        .process(e -> buildFaresImportEvent(e, State.FAILED))
                        .to(ROUTE_UPDATE_STATUS)
                    .when(and(exchangeProperty(STATUS).isEqualTo(NOT_FOUND), header(FARES_GTFS_IMPORT_STARTED).isNull()))
                        .log(LoggingLevel.INFO, correlation() + "No GTFS fares import job for folder ${header." + FARES_GTFS_IMPORT_FOLDER + "}: there is no fares import to follow")
                    .when(exchangeProperty(STATUS).isEqualTo(FINISHED))
                        .process(e -> buildFaresImportEvent(e, State.OK))
                        .to(ROUTE_UPDATE_STATUS)
                    .when(exchangeProperty(STATUS).isEqualTo(FAILED))
                        .log(LoggingLevel.WARN, correlation() + "GTFS fares import failed: ${exchangeProperty." + MESSAGE + "}")
                        .process(e -> buildFaresImportEvent(e, State.FAILED))
                        .to(ROUTE_UPDATE_STATUS)
                    .when(and(exchangeProperty(STATUS).isEqualTo(UNREACHABLE), simple("${header." + FARES_GTFS_IMPORT_UNREACHABLE_COUNTER + "} > " + FARES_GTFS_IMPORT_MAX_LOOKUP_RETRIES),
                            or(header(FARES_GTFS_IMPORT_EXPECTED).isEqualTo(true), header(FARES_GTFS_IMPORT_STARTED).isNotNull())))
                        .log(LoggingLevel.ERROR, correlation() + "Fares referential unreachable: the GTFS fares import of folder ${header." + FARES_GTFS_IMPORT_FOLDER + "} is failed")
                        .setProperty(MESSAGE, constant(FARES_REFERENTIAL_UNREACHABLE))
                        .process(e -> buildFaresImportEvent(e, State.FAILED))
                        .to(ROUTE_UPDATE_STATUS)
                    .when(and(exchangeProperty(STATUS).isEqualTo(UNREACHABLE), simple("${header." + FARES_GTFS_IMPORT_UNREACHABLE_COUNTER + "} > " + FARES_GTFS_IMPORT_MAX_LOOKUP_RETRIES)))
                        .log(LoggingLevel.WARN, correlation() + "Fares referential unreachable: the GTFS fares import of folder ${header." + FARES_GTFS_IMPORT_FOLDER + "} is not followed")
                    .when(simple("${header.loopCounter} > " + maxRetries))
                        .log(LoggingLevel.WARN, correlation() + "GTFS fares import job timed out. Stopping.")
                        .process(e -> buildFaresImportEvent(e, State.TIMEOUT))
                        .to(ROUTE_UPDATE_STATUS)
                    .otherwise()
                        .to(ROUTE_FARES_GTFS_IMPORT_RESCHEDULE_JOB)
                .end()
                .routeId(ROUTE_ID_FARES_GTFS_IMPORT_CHECK_JOB_STATUS);

        from(ROUTE_FARES_GTFS_IMPORT_RESCHEDULE_JOB)
                .choice()
                    .when(and(exchangeProperty(STATUS).isEqualTo(PROCESSING), header(FARES_GTFS_IMPORT_STARTED).isNull()))
                        .setHeader(FARES_GTFS_IMPORT_STARTED, constant(true))
                        .process(e -> buildFaresImportEvent(e, State.STARTED))
                        .to(ROUTE_UPDATE_STATUS)
                .end()
                .setBody(constant(""))
                .delay(retryDelay)
                .to(FARES_GTFS_IMPORT_POLL_STATUS_QUEUE)
                .routeId(ROUTE_ID_FARES_GTFS_IMPORT_RESCHEDULE_JOB);
    }

    private void checkJobStatus(Exchange e) {
        String provider = e.getIn().getHeader(FARES_GTFS_IMPORT_PROVIDER, String.class);
        String folder = e.getIn().getHeader(FARES_GTFS_IMPORT_FOLDER, String.class);
        try {
            Optional<FaresImportJob> job = faresGtfsImportService.getGtfsImportJob(provider, folder);
            e.getIn().setHeader(FARES_GTFS_IMPORT_UNREACHABLE_COUNTER, 0);
            if (job.isEmpty()) {
                e.setProperty(STATUS, NOT_FOUND);
                return;
            }
            e.setProperty(FARES_JOB_ID, job.get().id());
            e.setProperty(STATUS, job.get().status());
            e.setProperty(MESSAGE, job.get().errorMessage());
        } catch (RuntimeException ex) {
            log.warn("Error getting the GTFS fares import job of folder {} for {}: {}", folder, provider, ex.getMessage());
            e.getIn().setHeader(FARES_GTFS_IMPORT_UNREACHABLE_COUNTER, e.getIn().getHeader(FARES_GTFS_IMPORT_UNREACHABLE_COUNTER, 0, Integer.class) + 1);
            e.setProperty(STATUS, UNREACHABLE);
        }
    }

    private void launchFullFlexFaresImport(Exchange e) {
        byte[] gtfsZip = e.getIn().getBody(byte[].class);
        if (gtfsZip == null) {
            log.warn("GTFS-Flex only import: GTFS file {} not found, fares files are not imported", e.getIn().getHeader(FILE_HANDLE));
            e.setProperty(STATUS, SKIPPED);
            return;
        }
        Optional<FaresGtfsVersion> version = FaresGtfsVersion.of(ZipFileUtils.listFilesInZip(new ByteArrayInputStream(gtfsZip)));
        if (version.isEmpty()) {
            e.setProperty(STATUS, SKIPPED);
            return;
        }

        Provider provider = getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class));
        String referential = provider.chouetteInfo.referential;
        String uttuJobId = e.getIn().getHeader(JOB_ID, String.class);
        String folder = uttuJobId != null ? "uttu-" + uttuJobId : e.getIn().getHeader(CORRELATION_ID, String.class);
        e.getIn().setHeader(FARES_GTFS_IMPORT_PROVIDER, referential);
        e.getIn().setHeader(FARES_GTFS_IMPORT_FOLDER, folder);

        try {
            faresGtfsImportService.startGtfsImport(gtfsZip, e.getIn().getHeader(FILE_NAME, String.class), referential, folder, version.get());
            e.setProperty(STATUS, LAUNCHED);
        } catch (RuntimeException ex) {
            e.setProperty(STATUS, LAUNCH_FAILED);
            e.setProperty(MESSAGE, FARES_GTFS_IMPORT_NOT_LAUNCHED + " : " + ex.getMessage());
        }
    }

    private static void buildFaresImportEvent(Exchange e, State state) {
        JobEvent.Builder builder = JobEvent.providerJobBuilder(e)
                .timetableAction(TimetableAction.IMPORT_FARES)
                .state(state)
                .jobId(e.getProperty(FARES_JOB_ID, Long.class));
        String message = e.getProperty(MESSAGE, String.class);
        builder.description(StringUtils.isNotBlank(message) ? StringUtils.abbreviate(message, MAX_DESCRIPTION_LENGTH) : null);
        builder.build();
    }
}
