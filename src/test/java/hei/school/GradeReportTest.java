package hei.school;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

class GradeReportTest {

    @Test
    void transcriptShowsDurationAndActualTimeUsed() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        GradeReport reportBuilder = new GradeReport();
        ReflectionTestUtils.setField(reportBuilder, "jdbcTemplate", jdbcTemplate);
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.equals("SELECT * FROM student WHERE id = ?")) {
                return List.of(Map.of("reference", "STU1", "full_name", "Alice", "email", "alice@example.test",
                        "cohort", "L3"));
            }
            Map<String, Object> exercise = new HashMap<>();
            exercise.put("title", "Test minuté");
            exercise.put("deadline", Date.valueOf(LocalDate.now().plusDays(1)));
            exercise.put("duration_minutes", 10);
            exercise.put("max_points", BigDecimal.valueOf(20));
            exercise.put("submission_id", 9L);
            exercise.put("submitted_at", Timestamp.valueOf(LocalDateTime.now()));
            exercise.put("time_used_seconds", 125L);
            exercise.put("raw_points", null);
            exercise.put("feedback", null);
            return List.of(exercise);
        });

        Map<String, Object> report = reportBuilder.build(1);
        Map<?, ?> exercise = (Map<?, ?>) ((List<?>) report.get("exercises")).get(0);

        assertEquals(10, exercise.get("durationMinutes"));
        assertEquals(125L, exercise.get("timeUsedSeconds"));
    }
}
