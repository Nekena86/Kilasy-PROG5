package hei.school;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;

class ExerciseTimerTest {

    @Test
    void startCreatesOnePersistedAttemptAndReturnsItsOriginalStartTime() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        ExerciseController exerciseController = new ExerciseController();
        org.springframework.test.util.ReflectionTestUtils.setField(exerciseController, "jdbcTemplate", jdbcTemplate);
        LocalDateTime startedAt = LocalDateTime.now().minusMinutes(1);
        stubExerciseAndStudent(jdbcTemplate, 15, startedAt);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
        when(jdbcTemplate.queryForObject(anyString(), eq(Timestamp.class), any(Object[].class)))
                .thenReturn(Timestamp.valueOf(startedAt));

        ResponseEntity<?> response = exerciseController.start(8, Map.of("studentId", 3));
        ResponseEntity<?> repeatedResponse = exerciseController.start(8, Map.of("studentId", 3));

        assertEquals(200, response.getStatusCode().value());
        assertEquals(200, repeatedResponse.getStatusCode().value());
        Map<?, ?> result = assertInstanceOf(Map.class, response.getBody());
        Map<?, ?> repeatedResult = assertInstanceOf(Map.class, repeatedResponse.getBody());
        assertEquals(startedAt, result.get("startedAt"));
        assertEquals(startedAt, repeatedResult.get("startedAt"));
        assertEquals(15, result.get("durationMinutes"));
        verify(jdbcTemplate, org.mockito.Mockito.times(2)).update(
                eq("INSERT INTO exercise_attempt (exercise_id, student_id, started_at) VALUES (?, ?, ?) "
                        + "ON CONFLICT (exercise_id, student_id) DO NOTHING"),
                eq(8L), eq(3L), any(Timestamp.class));
    }

    @Test
    void acceptsSubmissionWithinTimeAndStoresActualUsage() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        LocalDateTime startedAt = LocalDateTime.now().minusSeconds(40);
        stubExerciseAndStudent(jdbcTemplate, 5, startedAt);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
        when(jdbcTemplate.queryForObject(eq("SELECT max(id) FROM submission"), eq(Long.class)))
                .thenReturn(44L);

        ResponseEntity<?> response = submissionController(jdbcTemplate)
                .submit(8, Map.of("studentId", 3, "content", "answer"));

        assertEquals(201, response.getStatusCode().value());
        Map<?, ?> result = assertInstanceOf(Map.class, response.getBody());
        long timeUsed = ((Number) result.get("timeUsedSeconds")).longValue();
        assertTrue(timeUsed >= 39 && timeUsed <= 42);
        verify(jdbcTemplate).update(
                eq("INSERT INTO submission (exercise_id, student_id, content, repo_url, submitted_at, time_used_seconds) "
                        + "VALUES (?, ?, ?, ?, ?, ?)"),
                eq(8L), eq(3L), eq("answer"), eq(null), any(Timestamp.class), any(Long.class));
    }

    @Test
    void rejectsSubmissionAfterTimerExpiresWith422() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        stubExerciseAndStudent(jdbcTemplate, 1, LocalDateTime.now().minusMinutes(2));
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);

        ResponseEntity<?> response = submissionController(jdbcTemplate)
                .submit(8, Map.of("studentId", 3, "content", "answer"));

        assertEquals(422, response.getStatusCode().value());
        assertTrue(((Map<?, ?>) response.getBody()).get("error").toString().contains("temps imparti"));
        org.mockito.Mockito.verify(jdbcTemplate, org.mockito.Mockito.never())
                .update(org.mockito.ArgumentMatchers.startsWith("INSERT INTO submission"), any(Object[].class));
    }

    @Test
    void requiresAnAttemptForTimedExercise() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        stubExerciseAndStudent(jdbcTemplate, 10, null);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);

        ResponseEntity<?> response = submissionController(jdbcTemplate)
                .submit(8, Map.of("studentId", 3, "content", "answer"));

        assertEquals(409, response.getStatusCode().value());
        assertTrue(((Map<?, ?>) response.getBody()).get("error").toString().contains("Démarrez"));
    }

    @Test
    void deadlinePenaltyStillAppliesToAnInTimeTimedSubmission() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        stubExerciseAndStudent(jdbcTemplate, 5, LocalDateTime.now().minusSeconds(30), -2);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
        when(jdbcTemplate.queryForObject(eq("SELECT max(id) FROM submission"), eq(Long.class)))
                .thenReturn(46L);

        ResponseEntity<?> response = submissionController(jdbcTemplate)
                .submit(8, Map.of("studentId", 3, "content", "answer"));

        assertEquals(201, response.getStatusCode().value());
        Map<?, ?> result = assertInstanceOf(Map.class, response.getBody());
        assertEquals(true, result.get("late"));
        assertEquals(2L, result.get("lateDays"));
        assertTrue(((Number) result.get("timeUsedSeconds")).longValue() < 60);
    }

    @Test
    void untimedSubmissionStillWorksAndLatePenaltyRemainsIndependent() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        stubExerciseAndStudent(jdbcTemplate, null, null);
        when(jdbcTemplate.queryForObject(anyString(), eq(Integer.class), any(Object[].class))).thenReturn(0);
        when(jdbcTemplate.queryForObject(eq("SELECT max(id) FROM submission"), eq(Long.class)))
                .thenReturn(45L);

        ResponseEntity<?> response = submissionController(jdbcTemplate)
                .submit(8, Map.of("studentId", 3, "content", "answer"));

        assertEquals(201, response.getStatusCode().value());
        Map<?, ?> result = assertInstanceOf(Map.class, response.getBody());
        assertEquals(null, result.get("timeUsedSeconds"));

        LatePenalty.Result penalty = LatePenalty.calculate(java.math.BigDecimal.valueOf(16),
                java.math.BigDecimal.valueOf(20), LocalDate.now().minusDays(2), LocalDate.now());
        assertEquals(2, penalty.daysLate());
        assertEquals(20, penalty.penaltyPercent());
    }

    @Test
    void timedExerciseCanBeCreatedWithoutDeadline() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        ExerciseController controller = new ExerciseController();
        org.springframework.test.util.ReflectionTestUtils.setField(controller, "jdbcTemplate", jdbcTemplate);
        when(jdbcTemplate.queryForObject(eq("SELECT max(id) FROM exercise"), eq(Long.class))).thenReturn(19L);

        ResponseEntity<?> response = controller.create(Map.of("title", "Test minuté", "durationMinutes", 12));

        assertEquals(201, response.getStatusCode().value());
        Map<?, ?> result = assertInstanceOf(Map.class, response.getBody());
        assertEquals(12, result.get("durationMinutes"));
        assertEquals(null, result.get("deadline"));
        verify(jdbcTemplate).update(anyString(), any(Object[].class));
    }

    private SubmissionController submissionController(JdbcTemplate jdbcTemplate) {
        return new SubmissionController(jdbcTemplate, mock(GradeNotificationService.class));
    }

    private void stubExerciseAndStudent(JdbcTemplate jdbcTemplate, Integer durationMinutes, LocalDateTime startedAt) {
        stubExerciseAndStudent(jdbcTemplate, durationMinutes, startedAt, 1);
    }

    private void stubExerciseAndStudent(
            JdbcTemplate jdbcTemplate, Integer durationMinutes, LocalDateTime startedAt, long deadlineOffsetDays) {
        when(jdbcTemplate.queryForList(anyString(), any(Object[].class))).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            if (sql.contains("FROM exercise WHERE")) {
                Map<String, Object> exercise = new HashMap<>();
                exercise.put("id", 8L);
                exercise.put("deadline", java.sql.Date.valueOf(LocalDate.now().plusDays(deadlineOffsetDays)));
                exercise.put("duration_minutes", durationMinutes);
                return List.of(exercise);
            }
            if (sql.contains("FROM student WHERE")) {
                return List.of(Map.of("id", 3L));
            }
            if (sql.contains("FROM exercise_attempt")) {
                return startedAt == null ? List.of()
                        : List.of(Map.of("started_at", Timestamp.valueOf(startedAt)));
            }
            return List.of();
        });
    }
}
