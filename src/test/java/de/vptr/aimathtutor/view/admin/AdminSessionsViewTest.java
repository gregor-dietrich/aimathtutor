package de.vptr.aimathtutor.view.admin;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.mockito.InjectMocks;
import org.mockito.Mock;

import de.vptr.aimathtutor.service.AnalyticsService;

@DisplayName("AdminSessionsView")
class AdminSessionsViewTest extends AbstractActivityViewTest {

    @Mock
    private AnalyticsService analyticsService;

    @InjectMocks
    private AdminSessionsView view;

    @Override
    AbstractAdminView view() {
        return this.view;
    }

    @Override
    String searchTooltip() {
        return "Search Sessions";
    }

    @SuppressWarnings("NullAway")
    @BeforeEach
    void setUp() {
        when(this.analyticsService.getSessions(eq(CREDENTIALS), any())).thenAnswer(invocation -> {
            this.asked.add(invocation.getArgument(1));
            return List.of();
        });
    }
}
