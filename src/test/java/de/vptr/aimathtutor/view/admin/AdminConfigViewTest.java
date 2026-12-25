package de.vptr.aimathtutor.view.admin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import jakarta.validation.ValidationException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import com.vaadin.flow.component.button.Button;
import com.vaadin.flow.component.combobox.ComboBox;
import com.vaadin.flow.component.tabs.Tabs;
import com.vaadin.flow.component.textfield.TextArea;
import com.vaadin.flow.component.textfield.TextField;

import de.vptr.aimathtutor.component.layout.ComponentTrees;
import de.vptr.aimathtutor.dto.AiConfigUpdateDto;
import de.vptr.aimathtutor.dto.ProviderTestResultDto;
import de.vptr.aimathtutor.service.ai.AiConfigKeys;
import de.vptr.aimathtutor.service.ai.AiConfigService;
import de.vptr.aimathtutor.service.ai.ProviderTestService;
import de.vptr.aimathtutor.util.NotificationUtil;

@DisplayName("AdminConfigView")
class AdminConfigViewTest extends AdminListViewTestSupport {

    private static final String NO_CHANGES = "No changes to save";
    private static final String PREFIX_LABEL = "Question Answering Prefix";

    @Mock
    private AiConfigService aiConfigService;

    @Mock
    private ProviderTestService providerTestService;

    @InjectMocks
    private AdminConfigView view;

    @Override
    AbstractAdminView view() {
        return this.view;
    }

    @BeforeEach
    void setUp() {
        final var config = Stream
                .of(AiConfigKeys.AI_TUTOR_ENABLED, AiConfigKeys.GOOGLE_MODEL, AiConfigKeys.GOOGLE_API_BASE_URL,
                        AiConfigKeys.GOOGLE_TEMPERATURE, AiConfigKeys.GOOGLE_MAX_TOKENS, AiConfigKeys.OPENAI_MODEL,
                        AiConfigKeys.OPENAI_ORGANIZATION_ID, AiConfigKeys.OPENAI_API_BASE_URL,
                        AiConfigKeys.OPENAI_MAX_TOKENS, AiConfigKeys.OLLAMA_API_URL, AiConfigKeys.OLLAMA_MODEL,
                        AiConfigKeys.OLLAMA_TEMPERATURE, AiConfigKeys.OLLAMA_MAX_TOKENS,
                        AiConfigKeys.PROMPT_QUESTION_PREFIX, AiConfigKeys.PROMPT_QUESTION_POSTFIX,
                        AiConfigKeys.PROMPT_TUTORING_PREFIX, AiConfigKeys.PROMPT_TUTORING_POSTFIX)
                .collect(Collectors.toMap(key -> key, AiConfigService::defaultValue));
        config.put(AiConfigKeys.AI_TUTOR_PROVIDER, "google");
        when(this.aiConfigService.getEffectiveConfig()).thenReturn(config);
        when(this.providerTestService.testGoogle(any())).thenReturn(ProviderTestResultDto.ok("reached"));
        this.navigate();
    }

    private void openPrompts() {
        this.findFirst(Tabs.class).setSelectedIndex(1);
    }

    /** Each update of every save so far, as {key, value, loaded value}. */
    @SuppressWarnings("unchecked")
    private List<List<List<String>>> saves(final int count) {
        final ArgumentCaptor<List<AiConfigUpdateDto>> updates = ArgumentCaptor.forClass(List.class);
        verify(this.aiConfigService, times(count)).updateMultipleConfigs(updates.capture(), any());
        return updates.getAllValues().stream()
                .map(save -> save.stream().map(
                        update -> List.of(update.configKey, update.configValue, String.valueOf(update.loadedValue)))
                        .toList())
                .toList();
    }

    private static List<String> update(final String key, final String value) {
        return List.of(key, value, AiConfigService.defaultValue(key));
    }

    @Test
    @DisplayName("changing one prompt sends only that one, with the loaded value")
    void testPrompts_oneChange() {
        this.openPrompts();
        this.find(TextArea.class, PREFIX_LABEL).setValue("new prefix");
        this.clickByText("Save");

        assertEquals(List.of(List.of(update(AiConfigKeys.PROMPT_QUESTION_PREFIX, "new prefix"))), this.saves(1));
    }

    @Test
    @DisplayName("changing one field of the selected provider sends only that one")
    void testProvider_oneField() {
        this.find(TextField.class, "API Base URL").setValue("https://example.com");
        this.clickByText("Save");

        assertEquals(List.of(List.of(update(AiConfigKeys.GOOGLE_API_BASE_URL, "https://example.com"))), this.saves(1));
    }

    @Test
    @DisplayName("switching the provider sends only the provider")
    @SuppressWarnings("unchecked")
    void testProvider_switchOnly() {
        this.find(ComboBox.class, "AI Provider").setValue("ollama");
        this.clickByText("Save");

        assertEquals(List.of(List.of(List.of(AiConfigKeys.AI_TUTOR_PROVIDER, "ollama", "google"))), this.saves(1));
    }

    @Test
    @DisplayName("saving an untouched page says so and calls no service, on both tabs")
    void testSave_untouched() {
        this.clickByText("Save");
        this.openPrompts();
        this.clickByText("Save");

        this.notifications.verify(() -> NotificationUtil.showInfo(NO_CHANGES), times(2));
        verify(this.aiConfigService, never()).updateMultipleConfigs(anyList(), any());
        assertTrue(ComponentTrees.descendants(this.view, Button.class).allMatch(Button::isEnabled));
    }

    @Test
    @DisplayName("after a save, the saved value is the loaded one")
    void testSave_twice() {
        this.openPrompts();
        final var prefix = this.find(TextArea.class, PREFIX_LABEL);
        prefix.setValue("first");
        this.clickByText("Save");
        this.clickByText("Save");
        this.notifications.verify(() -> NotificationUtil.showInfo(NO_CHANGES));

        prefix.setValue("second");
        this.clickByText("Save");

        assertEquals(List.of(List.of(update(AiConfigKeys.PROMPT_QUESTION_PREFIX, "first")),
                List.of(List.of(AiConfigKeys.PROMPT_QUESTION_PREFIX, "second", "first"))), this.saves(2));
    }

    @Test
    @DisplayName("a refused save keeps the typed text and the loaded value")
    void testSave_refused() {
        doThrow(new ValidationException("stale")).doNothing().when(this.aiConfigService)
                .updateMultipleConfigs(anyList(), any());
        this.openPrompts();
        final var prefix = this.find(TextArea.class, PREFIX_LABEL);
        prefix.setValue("typed");

        assertThrows(ValidationException.class, () -> this.clickByText("Save"));
        assertEquals("typed", this.find(TextArea.class, PREFIX_LABEL).getValue());

        // The harness skips the failure callback, which would re-enable the button
        ComponentTrees.descendants(this.view, Button.class).filter(b -> "Save".equals(b.getText()))
                .forEach(b -> b.setEnabled(true));
        this.clickByText("Save");

        final var sent = List.of(update(AiConfigKeys.PROMPT_QUESTION_PREFIX, "typed"));
        assertEquals(List.of(sent, sent), this.saves(2));
    }

    @Test
    @DisplayName("switching the provider while a save runs leaves its buttons disabled until the save completes")
    @SuppressWarnings("unchecked")
    void testSave_switchWhileRunning() {
        final var provider = this.find(ComboBox.class, "AI Provider");
        this.holdResults = true;
        provider.setValue("ollama");
        this.clickByText("Save");
        provider.setValue("openai");
        assertEquals(List.of(false, false, false), this.providerButtonsEnabled());

        this.held.forEach(Runnable::run);
        assertEquals(List.of(true, true, true), this.providerButtonsEnabled());
    }

    private List<Boolean> providerButtonsEnabled() {
        return ComponentTrees.descendants(this.view, Button.class).map(Button::isEnabled).toList();
    }

    @Test
    @DisplayName("Test Connection without a change tests and saves nothing")
    void testTest_unchanged() {
        this.clickByText("Test Connection");

        verify(this.providerTestService).testGoogle(CREDENTIALS);
        verify(this.aiConfigService, never()).updateMultipleConfigs(anyList(), any());
        this.notifications.verify(() -> NotificationUtil.showSuccess("reached"));
        assertTrue(ComponentTrees.descendants(this.view, Button.class).allMatch(Button::isEnabled));
    }

    @Test
    @DisplayName("Test Connection with a change saves it, then tests")
    void testTest_changed() {
        this.find(TextField.class, "Model").setValue("another-model");
        this.clickByText("Test Connection");

        final var order = inOrder(this.aiConfigService, this.providerTestService);
        order.verify(this.aiConfigService).updateMultipleConfigs(anyList(), any());
        order.verify(this.providerTestService).testGoogle(CREDENTIALS);
        assertEquals(List.of(List.of(update(AiConfigKeys.GOOGLE_MODEL, "another-model"))), this.saves(1));
    }
}
