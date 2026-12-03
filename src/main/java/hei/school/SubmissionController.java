package hei.school;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SubmissionController {

    private final JdbcTemplate jdbcTemplate;
    private final GradeNotificationService gradeNotificationService;

    public SubmissionController(JdbcTemplate jdbcTemplate, GradeNotificationService gradeNotificationService) {
        this.jdbcTemplate = jdbcTemplate;
        this.gradeNotificationService = gradeNotificationService;
    }

    @PostMapping("/exercises/{id}/submissions")
    public ResponseEntity<?> submit(@PathVariable long id, @RequestBody Map<String, Object> body) {
        if (body.get("studentId") == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "studentId est obligatoire"));
        }
        long studentId = ((Number) body.get("studentId")).longValue();
        String content = (String) body.get("content");
        String repoUrl = (String) body.get("repoUrl");
        if ((content == null || content.isBlank()) && (repoUrl == null || repoUrl.isBlank())) {
            return ResponseEntity.badRequest().body(Map.of("error", "Il faut du code ou un lien vers un dépôt GitHub"));
        }
        if (repoUrl != null && !repoUrl.isBlank() && !repoUrl.startsWith("https://github.com/")) {
            return ResponseEntity.badRequest().body(Map.of("error", "Le lien doit pointer vers GitHub"));
        }

        List<Map<String, Object>> exercises = jdbcTemplate.queryForList("SELECT * FROM exercise WHERE id = ?", id);
        if (exercises.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Exercice introuvable"));
        }
        List<Map<String, Object>> students = jdbcTemplate.queryForList("SELECT * FROM student WHERE id = ?", studentId);
        if (students.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Étudiant introuvable"));
        }
        Integer already = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM submission WHERE exercise_id = ? AND student_id = ?", Integer.class, id, studentId);
        if (already != null && already > 0) {
            return ResponseEntity.status(409).body(Map.of("error", "Cet étudiant a déjà soumis cet exercice"));
        }

        LocalDateTime now = LocalDateTime.now();
        java.sql.Date sqlDeadline = (java.sql.Date) exercises.get(0).get("deadline");
        LocalDate deadline = sqlDeadline == null ? null : sqlDeadline.toLocalDate();
        Object durationValue = exercises.get(0).get("duration_minutes");
        Long timeUsedSeconds = null;
        if (durationValue != null) {
            List<Map<String, Object>> attempts = jdbcTemplate.queryForList(
                    "SELECT started_at FROM exercise_attempt WHERE exercise_id = ? AND student_id = ?", id, studentId);
            if (attempts.isEmpty()) {
                return ResponseEntity.status(409).body(Map.of("error", "Démarrez l'exercice avant de le soumettre"));
            }
            LocalDateTime startedAt = ((Timestamp) attempts.get(0).get("started_at")).toLocalDateTime();
            LocalDateTime expiresAt = startedAt.plusMinutes(((Number) durationValue).longValue());
            if (!now.isBefore(expiresAt)) {
                return ResponseEntity.unprocessableEntity()
                        .body(Map.of("error", "Le temps imparti pour cet exercice est écoulé"));
            }
            timeUsedSeconds = Math.max(0, Duration.between(startedAt, now).getSeconds());
        }
        long lateDays = LatePenalty.daysLate(deadline, now.toLocalDate());
        boolean late = lateDays > 0;

        jdbcTemplate.update(
                "INSERT INTO submission (exercise_id, student_id, content, repo_url, submitted_at, time_used_seconds) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                id, studentId, content, repoUrl, Timestamp.valueOf(now), timeUsedSeconds);
        Long submissionId = jdbcTemplate.queryForObject("SELECT max(id) FROM submission", Long.class);

        Map<String, Object> result = new HashMap<>();
        result.put("id", submissionId);
        result.put("submittedAt", now);
        result.put("late", late);
        result.put("lateDays", lateDays);
        result.put("durationMinutes", durationValue);
        result.put("timeUsedSeconds", timeUsedSeconds);
        result.put("message", late ? "Soumission enregistrée, mais en retard" : "Soumission enregistrée");
        return ResponseEntity.status(201).body(result);
    }

    @GetMapping("/submissions/{id}")
    public ResponseEntity<?> get(@PathVariable long id) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT s.*, e.title, e.deadline, e.duration_minutes, e.max_points FROM submission s JOIN exercise e ON e.id = s.exercise_id WHERE s.id = ?",
                id);
        if (rows.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Soumission introuvable"));
        }
        Map<String, Object> row = rows.get(0);
        java.sql.Date sqlDeadline = (java.sql.Date) row.get("deadline");
        LocalDate deadline = sqlDeadline == null ? null : sqlDeadline.toLocalDate();
        LocalDateTime submittedAt = ((Timestamp) row.get("submitted_at")).toLocalDateTime();

        Map<String, Object> result = new HashMap<>();
        result.put("id", row.get("id"));
        result.put("exercise", row.get("title"));
        result.put("studentId", row.get("student_id"));
        result.put("content", row.get("content"));
        result.put("repoUrl", row.get("repo_url"));
        result.put("submittedAt", submittedAt);
        result.put("durationMinutes", row.get("duration_minutes"));
        result.put("timeUsedSeconds", row.get("time_used_seconds"));
        LatePenalty.Result penalty = row.get("raw_points") == null ? null : LatePenalty.calculate(
                (BigDecimal) row.get("raw_points"), (BigDecimal) row.get("max_points"), deadline,
                submittedAt.toLocalDate());
        long lateDays = LatePenalty.daysLate(deadline, submittedAt.toLocalDate());
        result.put("late", lateDays > 0);
        result.put("lateDays", lateDays);
        if (row.get("raw_points") != null) {
            double raw = ((BigDecimal) row.get("raw_points")).doubleValue();
            result.put("rawPoints", raw);
            result.put("rawGrade", penalty.rawGrade());
            result.put("penaltyPercent", penalty.penaltyPercent());
            result.put("grade", penalty.grade());
            result.put("feedback", row.get("feedback"));
        }
        return ResponseEntity.ok(result);
    }

    @PutMapping("/submissions/{id}/grade")
    public ResponseEntity<?> grade(@PathVariable long id, @RequestBody Map<String, Object> body) {
        if (body.get("points") == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "points est obligatoire"));
        }
        double points = ((Number) body.get("points")).doubleValue();
        String feedback = (String) body.get("feedback");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT s.*, e.title, e.deadline, e.duration_minutes, e.max_points, st.full_name, st.email, st.phone "
                        + "FROM submission s JOIN exercise e ON e.id = s.exercise_id JOIN student st ON st.id = s.student_id "
                        + "WHERE s.id = ?",
                id);
        if (rows.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Soumission introuvable"));
        }
        Map<String, Object> row = rows.get(0);
        double max = ((BigDecimal) row.get("max_points")).doubleValue();
        if (points < 0 || points > max) {
            return ResponseEntity.badRequest().body(Map.of("error", "Les points doivent être entre 0 et " + max));
        }

        jdbcTemplate.update("UPDATE submission SET raw_points = ?, feedback = ?, graded_at = now() WHERE id = ?",
                points, feedback, id);

        java.sql.Date sqlDeadline = (java.sql.Date) row.get("deadline");
        LocalDate deadline = sqlDeadline == null ? null : sqlDeadline.toLocalDate();
        LocalDateTime submittedAt = ((Timestamp) row.get("submitted_at")).toLocalDateTime();
        LatePenalty.Result penalty = LatePenalty.calculate(BigDecimal.valueOf(points), BigDecimal.valueOf(max),
                deadline, submittedAt.toLocalDate());
        double grade = penalty.grade().doubleValue();
        boolean late = penalty.daysLate() > 0;

        String fullName = (String) row.get("full_name");
        String title = (String) row.get("title");
        gradeNotificationService.notifyGrade(fullName, (String) row.get("email"), (String) row.get("phone"),
                title, penalty, feedback);

        Map<String, Object> result = new HashMap<>();
        result.put("id", id);
        result.put("rawPoints", points);
        result.put("maxPoints", max);
        result.put("rawGrade", penalty.rawGrade());
        result.put("grade", grade);
        result.put("late", late);
        result.put("lateDays", penalty.daysLate());
        result.put("penaltyPercent", penalty.penaltyPercent());
        result.put("feedback", feedback);
        return ResponseEntity.ok(result);
    }
}
