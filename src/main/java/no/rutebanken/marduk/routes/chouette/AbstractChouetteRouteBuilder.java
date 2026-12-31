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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.common.base.Strings;
import no.rutebanken.marduk.Constants;
import no.rutebanken.marduk.domain.Provider;
import no.rutebanken.marduk.routes.BaseRouteBuilder;
import no.rutebanken.marduk.routes.status.JobEvent;
import no.rutebanken.marduk.services.QuartzService;
import org.apache.camel.Exchange;
import org.apache.camel.Message;
import org.apache.camel.builder.ThreadPoolBuilder;
import org.apache.hc.client5.http.entity.mime.MultipartEntityBuilder;
import org.apache.hc.core5.http.ContentType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;

import java.io.IOException;
import java.io.InputStream;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;

import static no.rutebanken.marduk.Constants.*;

public abstract class AbstractChouetteRouteBuilder extends BaseRouteBuilder {

	@Value("${rutebanken.autotransferdata.enabled}")
	private boolean autoTransferData;

	protected ExecutorService allProvidersExecutorService;

	@Autowired
	QuartzService quartzService;

    @Override
	public synchronized void configure() throws Exception {
		super.configure();

		if (allProvidersExecutorService == null) {
			ThreadPoolBuilder poolBuilder = new ThreadPoolBuilder(getContext());
			allProvidersExecutorService =
					poolBuilder
	        		.poolSize(20)
	        		.maxPoolSize(20)
	        		.maxQueueSize(1000)
	        		.build("allProvidersExecutorService");
        }
	}

	protected void toGenericChouetteMultipart(Exchange exchange) throws IOException {
	    String jsonPart = exchange.getIn().getHeader(JSON_PART, String.class);
	    if (Strings.isNullOrEmpty(jsonPart)) {
	        throw new IllegalArgumentException("No json data");
	    }
	
	    MultipartEntityBuilder entityBuilder = MultipartEntityBuilder.create();
	    entityBuilder.addBinaryBody("parameters", addExportScope(jsonPart, exchange.getIn().getHeader(CURRENT_EXPORT, String.class)).getBytes(), ContentType.DEFAULT_BINARY, "parameters.json");

        Message message = exchange.getMessage();
        message.setBody(entityBuilder.build());
	    message.setHeaders(exchange.getIn().getHeaders());
	    message.setHeader(Exchange.CONTENT_TYPE, simple("multipart/form-data"));
	}

	static String addExportScope(String jsonPart, String currentExport) throws IOException {
		List<Map<String, String>> exportScope = Strings.isNullOrEmpty(currentExport) ? null : new ExportJsonMapper().fromJson(currentExport).getExportScope();
		if (exportScope == null || exportScope.isEmpty()) {
			return jsonPart;
		}
		ObjectMapper mapper = new ObjectMapper();
		JsonNode job = mapper.readTree(jsonPart);
		job.get("parameters").forEach(parameters -> ((ObjectNode) parameters).set("export_scope", mapper.valueToTree(exportScope)));
		return mapper.writeValueAsString(job);
	}

	protected void toImportMultipart(Exchange exchange) {
	    String fileName = exchange.getIn().getHeader(FILE_NAME, String.class);
	    if (Strings.isNullOrEmpty(fileName)) {
	        throw new IllegalArgumentException("No file handle");
	    }
	
	    String jsonPart = exchange.getIn().getHeader(JSON_PART, String.class);
	    if (Strings.isNullOrEmpty(jsonPart)) {
	        throw new IllegalArgumentException("No json data");
	    }
	
	    InputStream inputStream = exchange.getIn().getBody(InputStream.class);
	    if (inputStream == null) {
	        throw new IllegalArgumentException("No data");
	    }
	
	    MultipartEntityBuilder entityBuilder = MultipartEntityBuilder.create();
	    entityBuilder.addBinaryBody("parameters", exchange.getIn().getHeader(JSON_PART, String.class).getBytes(), ContentType.DEFAULT_BINARY, "parameters.json");
	    entityBuilder.addBinaryBody("feed", inputStream, ContentType.DEFAULT_BINARY, fileName);
	
	    exchange.getOut().setBody(entityBuilder.build());
	    exchange.getOut().setHeaders(exchange.getIn().getHeaders());
	    exchange.getOut().setHeader(Exchange.CONTENT_TYPE, simple("multipart/form-data"));
	    exchange.getOut().setHeader("Accept", "application/json");
	}

	public boolean isValidationExportScheduled(Exchange exchange) {
		Long providerId = exchange.getIn().getHeader(Constants.PROVIDER_ID, Long.class);
		Integer importConfigurationId = exchange.getIn().getHeader(IMPORT_CONFIGURATION_ID, Integer.class);
		if (providerId == null || importConfigurationId == null) {
			// this is not an automatic import
			return false;
		}
		// check if export validation trigger is in the future
		Provider provider = getProviderRepository().getProvider(providerId);
		String triggerName = QuartzService.getAutomaticChouetteValidationExportJobTriggerName(provider,
				importConfigurationId);
		return quartzService.getNextFireTimeForTrigger(triggerName)
				.map(triggerDate -> triggerDate.after(new Date()))
				.orElse(false);
	}

	public boolean shouldTransferData(Exchange exchange) {

		if (!isAutoTransferData()) {
			return false;
		}

		Provider currentProvider = getProviderRepository().getProvider(exchange.getIn().getHeader(Constants.PROVIDER_ID, Long.class));
		return currentProvider.chouetteInfo.migrateDataToProvider != null;
	}

	public boolean isAutoTransferData() {
		return autoTransferData;
	}


	/**
	 * Sets headers required by job status polling queue (cf ChouettePollJobStatusRoute)
	 * @param e
	 * @param jobId
	 * @param jobStatusUrl
	 * @param routingDestination
	 */
	public void setExportPollingHeaders(Exchange e, String jobId, String jobStatusUrl, String routingDestination) {
		e.getOut().setHeader(Constants.CORRELATION_ID, e.getIn().getHeader(Constants.CORRELATION_ID, UUID.randomUUID().toString()));
		e.getOut().setHeader(JOB_STATUS_URL, jobStatusUrl);
		e.getOut().setHeader(Constants.JOB_ID, jobId);
		e.getOut().setHeader(Constants.JOB_STATUS_ROUTING_DESTINATION, constant(routingDestination));
		e.getOut().setHeader(Constants.JOB_STATUS_JOB_TYPE, constant(JobEvent.TimetableAction.EXPORT.name()));
	}

}
