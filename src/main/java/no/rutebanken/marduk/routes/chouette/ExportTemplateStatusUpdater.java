package no.rutebanken.marduk.routes.chouette;

import no.rutebanken.marduk.domain.ExportTemplate;
import no.rutebanken.marduk.domain.Provider;
import no.rutebanken.marduk.repository.ExportTemplateDAO;
import no.rutebanken.marduk.repository.ProviderRepository;
import no.rutebanken.marduk.routes.chouette.json.Status;
import org.apache.camel.Exchange;
import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.Strings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import static no.rutebanken.marduk.Constants.EXPORT_CONFIGURATION_ID;
import static no.rutebanken.marduk.Constants.PROVIDER_ID;

/**
 * Saves the status of the export template an export was launched from (header {@code EXPORT_CONFIGURATION_ID}).
 * Does nothing for exports not launched from a template.
 * Best effort: errors are logged and never thrown, so that they cannot prevent the job status event from being sent.
 */
@Component
public class ExportTemplateStatusUpdater {

    private static final Logger log = LoggerFactory.getLogger(ExportTemplateStatusUpdater.class);
    private static final String MOBIITI_TECHNIQUE = "mobiiti_technique";

    private final ProviderRepository providerRepository;
    private final ExportTemplateDAO exportTemplateDAO;

    public ExportTemplateStatusUpdater(ProviderRepository providerRepository, ExportTemplateDAO exportTemplateDAO) {
        this.providerRepository = providerRepository;
        this.exportTemplateDAO = exportTemplateDAO;
    }

    public void markFailed(Exchange e) {
        update(e, Status.FAILED);
    }

    public void update(Exchange e, Status status) {
        String exportConfigurationId = e.getIn().getHeader(EXPORT_CONFIGURATION_ID, String.class);
        if (exportConfigurationId == null) {
            return;
        }
        try {
            Long providerId = e.getIn().getHeader(PROVIDER_ID, Long.class);
            Provider provider = providerId == null ? providerRepository.findByName(MOBIITI_TECHNIQUE) : providerRepository.getProvider(providerId);
            String providerName = provider != null && provider.getChouetteInfo() != null ? provider.getChouetteInfo().getReferential() : null;
            if (StringUtils.isBlank(providerName)) {
                log.warn("No referential found for provider {} : status {} not saved on export template {}", providerId, status, exportConfigurationId);
                return;
            }
            ExportTemplate export = exportTemplateDAO.getById(Strings.CS.removeStart(providerName, "mobiiti_"), exportConfigurationId);
            if (export == null) {
                log.warn("Export template {} not found for referential {} : status {} not saved", exportConfigurationId, providerName, status);
                return;
            }
            export.setStatus(status.name());
            exportTemplateDAO.saveExportTemplate(providerName, export);
        } catch (Exception ex) {
            log.error("Unable to save status {} on export template {}", status, exportConfigurationId, ex);
        }
    }
}
