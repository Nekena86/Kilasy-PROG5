package hei.school;

import java.time.LocalDate;
import java.time.Duration;
import java.time.LocalDateTime;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExerciseController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @GetMapping("/exercises")
    public List<Exercise> list() {
        return jdbcTemplate.query("SELECT * FROM exercise ORDER BY deadline", (rs, i) -> {
            return mapExercise(rs);
        });
    }

    @GetMapping("/exercises/{id}")
    public ResponseEntity<?> get(@PathVariable long id) {
        List<Exercise> found = jdbcTemplate.query("SELECT * FROM exercise WHERE id = ?", (rs, i) -> {
            return mapExercise(rs);
        }, id);
        if (found.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Exercice introuvable"));
        }
        return ResponseEntity.ok(found.get(0));
    }

    @PostMapping("/exercises")
    public ResponseEntity<?> create(@RequestBody Map<String, Object> body) {
        String title = (String) body.get("title");
        if (title == null || title.trim().isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "Le titre est obligatoire"));
        }
        LocalDate deadline = null;
        if (body.get("deadline") != null) {
            try {
                deadline = LocalDate.parse((String) body.get("deadline"));
            } catch (Exception ex) {
                return ResponseEntity.badRequest().body(Map.of("error", "L'échéance doit être au format AAAA-MM-JJ"));
            }
        }
        Integer durationMinutes = null;
        if (body.get("durationMinutes") != null) {
            if (!(body.get("durationMinutes") instanceof Number durationValue)
                    || !Double.isFinite(durationValue.doubleValue())
                    || durationValue.doubleValue() != Math.rint(durationValue.doubleValue())
                    || durationValue.doubleValue() <= 0
                    || durationValue.doubleValue() > Integer.MAX_VALUE) {
                return ResponseEntity.badRequest().body(Map.of("error", "La durée doit être un nombre entier positif de minutes"));
            }
            durationMinutes = (int) durationValue.doubleValue();
        }
        if (deadline == null && durationMinutes == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Une échéance ou une durée est obligatoire"));
        }
        if (deadline != null && deadline.isBefore(LocalDate.now())) {
            return ResponseEntity.badRequest().body(Map.of("error", "L'échéance doit être dans le futur"));
        }
        double maxPoints = 20;
        if (body.get("maxPoints") != null) {
            maxPoints = ((Number) body.get("maxPoints")).doubleValue();
        }
        if (maxPoints <= 0) {
            return ResponseEntity.badRequest().body(Map.of("error", "Le barème doit être positif"));
        }
        // TODO: get the logged-in teacher once authentication exists
        long teacherId = 1;
        if (body.get("teacherId") != null) {
            teacherId = ((Number) body.get("teacherId")).longValue();
        }

        jdbcTemplate.update(
                "INSERT INTO exercise (teacher_id, title, description, max_points, deadline, duration_minutes) VALUES (?, ?, ?, ?, ?, ?)",
                teacherId, title, body.get("description"), maxPoints,
                deadline == null ? null : java.sql.Date.valueOf(deadline), durationMinutes);
        Long id = jdbcTemplate.queryForObject("SELECT max(id) FROM exercise", Long.class);

        Map<String, Object> result = new HashMap<>();
        result.put("id", id);
        result.put("title", title);
        result.put("maxPoints", maxPoints);
        result.put("deadline", deadline);
        result.put("durationMinutes", durationMinutes);
        System.out.println("Nouvel exercice créé : " + title + " (id " + id + ")");
        return ResponseEntity.status(201).body(result);
    }

    @PostMapping("/exercises/{id}/start")
    public ResponseEntity<?> start(@PathVariable long id, @RequestBody Map<String, Object> body) {
        if (!(body.get("studentId") instanceof Number studentIdValue)) {
            return ResponseEntity.badRequest().body(Map.of("error", "studentId est obligatoire"));
        }
        long studentId = studentIdValue.longValue();

        List<Map<String, Object>> exercises = jdbcTemplate.queryForList("SELECT * FROM exercise WHERE id = ?", id);
        if (exercises.isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Exercice introuvable"));
        }
        Object durationValue = exercises.get(0).get("duration_minutes");
        if (durationValue == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Cet exercice n'est pas minuté"));
        }
        if (jdbcTemplate.queryForList("SELECT * FROM student WHERE id = ?", studentId).isEmpty()) {
            return ResponseEntity.status(404).body(Map.of("error", "Étudiant introuvable"));
        }
        Integer alreadySubmitted = jdbcTemplate.queryForObject(
                "SELECT count(*) FROM submission WHERE exercise_id = ? AND student_id = ?", Integer.class, id, studentId);
        if (alreadySubmitted != null && alreadySubmitted > 0) {
            return ResponseEntity.status(409).body(Map.of("error", "Cet étudiant a déjà soumis cet exercice"));
        }

        LocalDateTime requestedAt = LocalDateTime.now();
        jdbcTemplate.update(
                "INSERT INTO exercise_attempt (exercise_id, student_id, started_at) VALUES (?, ?, ?) "
                        + "ON CONFLICT (exercise_id, student_id) DO NOTHING",
                id, studentId, Timestamp.valueOf(requestedAt));
        Timestamp startedAt = jdbcTemplate.queryForObject(
                "SELECT started_at FROM exercise_attempt WHERE exercise_id = ? AND student_id = ?",
                Timestamp.class, id, studentId);

        Map<String, Object> result = new HashMap<>();
        result.put("exerciseId", id);
        result.put("studentId", studentId);
        result.put("startedAt", startedAt.toLocalDateTime());
        result.put("durationMinutes", ((Number) durationValue).intValue());
        result.put("elapsedSeconds", Math.max(0, Duration.between(startedAt.toLocalDateTime(), LocalDateTime.now()).getSeconds()));
        return ResponseEntity.ok(result);
    }

    private Exercise mapExercise(java.sql.ResultSet rs) throws java.sql.SQLException {
        Exercise exercise = new Exercise();
        exercise.setId(rs.getLong("id"));
        exercise.setTeacherId(rs.getLong("teacher_id"));
        exercise.setTitle(rs.getString("title"));
        exercise.setDescription(rs.getString("description"));
        exercise.setMaxPoints(rs.getDouble("max_points"));
        java.sql.Date deadline = rs.getDate("deadline");
        exercise.setDeadline(deadline == null ? null : deadline.toLocalDate());
        exercise.setDurationMinutes((Integer) rs.getObject("duration_minutes"));
        return exercise;
    }
}
