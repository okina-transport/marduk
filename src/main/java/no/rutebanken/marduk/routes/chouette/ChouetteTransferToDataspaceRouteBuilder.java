/*
 * Licensed under the EUPL, Version 1.2 or – as soon they will be approved by
 * the European Commission - subsequent versions of the EUPL (the "Licence");
 * You may not use this work except in compliance with the Licence.
 * You may obtain a copy of the Licence at:
 *
 *   https://joinup.ec.europa.eu/software/page/eupl
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the Licence is distributed on an "AS IS" basis,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the Licence for the specific language governing permissions and
 * limitations under the Licence.
 *
 */

package no.rutebanken.marduk.routes.chouette;

import no.rutebanken.marduk.Constants;
import no.rutebanken.marduk.utils.SendMail;
import no.rutebanken.marduk.domain.Provider;
import no.rutebanken.marduk.routes.chouette.json.Parameters;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.routes.status.JobEvent.State;
import no.rutebanken.marduk.routes.status.JobEvent.TimetableAction;
import org.apache.camel.Exchange;
import org.apache.camel.LoggingLevel;
import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.UUID;

import static no.rutebanken.marduk.Constants.JOB_STATUS_JOB_VALIDATION_LEVEL;
import static no.rutebanken.marduk.Constants.CHOUETTE_REFERENTIAL;
import static no.rutebanken.marduk.Constants.FILE_NAME;
import static no.rutebanken.marduk.Constants.JSON_PART;
import static no.rutebanken.marduk.Constants.PROVIDER_ID;
import static no.rutebanken.marduk.Constants.RECIPIENTS;
import static no.rutebanken.marduk.Constants.WORKLOW;
import static no.rutebanken.marduk.utils.Utils.getLastPathElementOfUrl;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_CHOUETTE_TH_SM_GENERATION_ON_TRANSFER;
import static no.rutebanken.marduk.utils.constants.RouteDeclarationConstants.ROUTE_UPDATE_STATUS;

/**
 * Transfers data from one space to another in Chouette
 */
@Component
public class ChouetteTransferToDataspaceRouteBuilder extends AbstractChouetteRouteBuilder {

    @Value("${chouette.url}")
    private String chouetteUrl;

	@Value("${client.name}")
	private String client;

	@Value("${server.name}")
	private String server;

	@Autowired
	SendMail sendMail;

    @Override
    public void configure() throws Exception {
        super.configure();

        from("jms:queue:ChouetteTransferExportQueue?transacted=true").streamCache(Boolean.TRUE)
				.transacted()
        		.log(LoggingLevel.INFO, getClass().getName(), "Starting Chouette transfer for provider with id ${header." + PROVIDER_ID + "}")
                .process(e -> { 
                	// Add correlation id only if missing
                	e.getIn().setHeader(Constants.CORRELATION_ID, e.getIn().getHeader(Constants.CORRELATION_ID,UUID.randomUUID().toString()));
                	e.getIn().setHeader(Constants.FILE_HANDLE,"transfer.zip");
                	Provider provider = getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class));
                	Provider destProvider = getProviderRepository().getProvider(provider.chouetteInfo.migrateDataToProvider);
					e.getIn().setHeader(CHOUETTE_REFERENTIAL, provider.chouetteInfo.referential);
                	e.getIn().setHeader(JSON_PART, Parameters.getTransferExportParameters(provider, destProvider));
	                e.getIn().removeHeader(Constants.JOB_ID);
                })
				.process(e -> JobEvent.providerJobBuilder(e).timetableAction(TimetableAction.DATASPACE_TRANSFER).state(State.PENDING).build())
		        .to(ROUTE_UPDATE_STATUS)
                .log(LoggingLevel.INFO,correlation()+"Creating multipart request")
                .process(this::toGenericChouetteMultipart)
                .toD(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/exporter/transfer")
                .process(e -> {
                    e.getIn().setHeader(Constants.JOB_STATUS_URL, e.getIn().getHeader("Location").toString());
	                e.getIn().setHeader(Constants.JOB_ID, getLastPathElementOfUrl(e.getIn().getHeader("Location", String.class)));
                    e.getIn().setHeader(Constants.JOB_STATUS_ROUTING_DESTINATION,"direct:processTransferExportResult");
                    e.getIn().setHeader(Constants.JOB_STATUS_JOB_TYPE, JobEvent.TimetableAction.DATASPACE_TRANSFER.name());
                    })
                .log(LoggingLevel.INFO,correlation()+"Sending transfer export to poll job status")
                .to("log:" + getClass().getName() + "?level=INFO&showAll=true&multiline=true")
		        .removeHeader("loopCounter")
                .to("jms:queue:ChouettePollStatusQueue")
                .routeId("chouette-send-transfer-job");

 		 from("direct:processTransferExportResult")
 		        .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
 		        .setBody(constant(""))
 		        .choice()
 		        .when(simple("${header.action_report_result} == 'OK'"))
				 	.process(e -> JobEvent.providerJobBuilder(e).timetableAction(JobEvent.TimetableAction.DATASPACE_TRANSFER).state(State.OK).build())
					.to(ROUTE_UPDATE_STATUS)
					.process(e -> {
	            		// Update provider, now context switches to next provider level
	            		Provider currentProvider = getProviderRepository().getProvider(e.getIn().getHeader(PROVIDER_ID, Long.class));
	            		e.getIn().setHeader(Constants.ORIGINAL_PROVIDER_ID,e.getIn().getHeader(Constants.ORIGINAL_PROVIDER_ID,e.getIn().getHeader(Constants.PROVIDER_ID)));
	            		e.getIn().setHeader(Constants.PROVIDER_ID, currentProvider.chouetteInfo.migrateDataToProvider);
					})
					.to("direct:checkScheduledJobsBeforeTriggeringRBSpaceValidation")
					// Regenerate the TH SM file of the transferred referential, asynchronously so it cannot fail the transfer.
					// Last step of the branch: a rollback of an earlier step must not trigger a second generation on redelivery
					.wireTap(ROUTE_CHOUETTE_TH_SM_GENERATION_ON_TRANSFER)
				.endChoice()
 		        .when(simple("${header.action_report_result} == 'NOK'"))
 		        	.log(LoggingLevel.INFO,correlation() + "Transfer failed")
				 	.process(this::setStateAndSendMailFailed)
 	 		        .to(ROUTE_UPDATE_STATUS)
 		        .otherwise()
 		            .log(LoggingLevel.ERROR,correlation() + "Something went wrong on transfer")
				 	.process(this::setStateAndSendMailFailed)
 	 		        .to(ROUTE_UPDATE_STATUS)
 		        .end()
 		        .routeId("chouette-process-transfer-status");
 	
 		 // Check that no other import jobs in status SCHEDULED exists for this referential. If so, do not trigger export
 		from("direct:checkScheduledJobsBeforeTriggeringRBSpaceValidation")
 			.setProperty("job_status_url",simple(chouetteUrl + "/chouette_iev/referentials/${header." + CHOUETTE_REFERENTIAL + "}/jobs?timetableAction=importer&status=SCHEDULED&status=STARTED")) // TODO: check on validator as well?
 			.toD("${exchangeProperty.job_status_url}")
 			.choice()
 			.when().jsonpath("$.*[?(@.status == 'SCHEDULED')].status")
 				.log(LoggingLevel.INFO,correlation()+"Transfer ok, skipping validation as ther are more import jobs active")
             .otherwise()
 				.log(LoggingLevel.INFO,correlation()+"Transfer ok, triggering validation.")
 		        .setBody(constant(""))
 		        .to("log:" + getClass().getName() + "?level=DEBUG&showAll=true&multiline=true")
				.setHeader(JOB_STATUS_JOB_VALIDATION_LEVEL,constant(JobEvent.TimetableAction.VALIDATION_LEVEL_2.name()))
				.to("jms:queue:ChouetteValidationQueue")
             .end()
             .routeId("chouette-process-job-list-after-transfer");

    }

	private void sendMailTransferFailed(Exchange e) {
		String recipientString = e.getIn().getHeader(RECIPIENTS, String.class);
		String[] recipients = recipientString != null ? recipientString.trim().split(",") : null;
		String referential = e.getIn().getHeader(CHOUETTE_REFERENTIAL, String.class);
		String fileName = e.getIn().getHeader(FILE_NAME, String.class);
		if(recipients != null) {
			for (String recipient : recipients) {
				if (StringUtils.isNotEmpty(recipient)) {
					sendMail.sendEmail(client.toUpperCase() + " - " + server.toUpperCase() + " Referentiel Mobi-iti - Nouvelle integration de donnees du reseau de " + referential,
							recipient,
							"Bonjour,"
									+ "\nLe transfert du fichier: " + fileName + " a échoué.",
							null);
				}
			}
		}
	}

	private void setStateAndSendMailFailed(Exchange e) {
		JobEvent.providerJobBuilder(e).timetableAction(JobEvent.TimetableAction.DATASPACE_TRANSFER).state(State.FAILED).build();
		if (e.getIn().getHeader(WORKLOW, String.class) != null) {
			sendMailTransferFailed(e);
		}
	}

}


