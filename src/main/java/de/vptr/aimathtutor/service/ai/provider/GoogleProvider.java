package de.vptr.aimathtutor.service.ai.provider;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;

import org.jboss.logging.Logger;

import de.vptr.aimathtutor.dto.AiFeedbackDto;
import de.vptr.aimathtutor.dto.ConversationContextDto;
import de.vptr.aimathtutor.dto.GraspableEventDto;
import de.vptr.aimathtutor.service.ai.GoogleService;

/**
 * Google AI provider for analyzing math actions and answering questions.
 */
@ApplicationScoped
public class GoogleProvider extends AbstractProvider {

    private static final Logger LOG = Logger.getLogger(GoogleProvider.class);

    @Inject
    GoogleService googleService;

    @Override
    public boolean isAvailable() {
        return this.googleService.isConfigured();
    }

    @Override
    public AiFeedbackDto analyzeMathAction(final GraspableEventDto event, final ConversationContextDto context) {
        LOG.debug("Analyzing math action with Google AI");

        final var prompt = this.promptBuilderService.buildMathTutoringPrompt(event, context);
        final var response = this.googleService.generateContent(prompt);
        return this.jsonRepairService.parseFeedbackFromJson(response);
    }

    @Override
    protected String generateContent(final String prompt) {
        return this.googleService.generateContent(prompt);
    }
}
