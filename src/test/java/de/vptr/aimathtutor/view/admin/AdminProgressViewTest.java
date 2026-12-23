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

@DisplayName("AdminProgressView")
class AdminProgressViewTest extends AbstractActivityViewTest {

    @Mock
    private AnalyticsService analyticsService;

    @InjectMocks
    private AdminProgressView view;

    @Override
    AbstractAdminView view() {
        return this.view;
    }

    @Override
    String searchTooltip() {
        return "Search Students";
    }

    @SuppressWarnings("NullAway")
    @BeforeEach
    void setUp() {
        when(this.analyticsService.getProgressSummaries(eq(CREDENTIALS), any())).thenAnswer(invocation -> {
            this.asked.add(invocation.getArgument(1));
            return List.of();
        });
    }
}
