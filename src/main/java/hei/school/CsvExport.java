package hei.school;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Grades export for the registrar's office (opened in Excel, semicolon separator).
 */
@RestController
public class CsvExport {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @GetMapping("/exports/grades.csv")
    public ResponseEntity<String> export() {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT st.reference, st.full_name, st.email, st.cohort, e.title, e.deadline, e.duration_minutes, "
                        + "s.submitted_at, s.time_used_seconds, s.raw_points, e.max_points, "
                        + "(s.submitted_at::date > e.deadline) AS late "
                        + "FROM submission s JOIN student st ON st.id = s.student_id JOIN exercise e ON e.id = s.exercise_id "
                        + "ORDER BY st.full_name, e.deadline");

        StringBuilder csv = new StringBuilder();
        csv.append("reference;etudiant;email;promotion;exercice;echeance;duree_minutes;temps_utilise_secondes;soumis_le;en_retard;jours_retard;")
                .append("note_brute_sur_20;penalite_pourcentage;note_sur_20\n");
        for (Map<String, Object> row : rows) {
            String note = "";
            String rawGrade = "";
            String penaltyPercent = "";
            java.sql.Date sqlDeadline = (java.sql.Date) row.get("deadline");
            java.time.LocalDate deadline = sqlDeadline == null ? null : sqlDeadline.toLocalDate();
            java.time.LocalDate submittedDate = ((java.sql.Timestamp) row.get("submitted_at")).toLocalDateTime().toLocalDate();
            if (row.get("raw_points") != null) {
                LatePenalty.Result penalty = LatePenalty.calculate((BigDecimal) row.get("raw_points"),
                        (BigDecimal) row.get("max_points"), deadline, submittedDate);
                rawGrade = penalty.rawGrade().toPlainString().replace('.', ',');
                penaltyPercent = String.valueOf(penalty.penaltyPercent());
                note = penalty.grade().toPlainString().replace('.', ',');
            }
            long lateDays = LatePenalty.daysLate(deadline, submittedDate);
            csv.append(row.get("reference")).append(';')
                    .append(row.get("full_name")).append(';')
                    .append(row.get("email")).append(';')
                    .append(row.get("cohort")).append(';')
                    .append(row.get("title")).append(';')
                    .append(row.get("deadline") == null ? "" : row.get("deadline")).append(';')
                    .append(row.get("duration_minutes") == null ? "" : row.get("duration_minutes")).append(';')
                    .append(row.get("time_used_seconds") == null ? "" : row.get("time_used_seconds")).append(';')
                    .append(row.get("submitted_at")).append(';')
                    .append(Boolean.TRUE.equals(row.get("late")) ? "oui" : "non").append(';')
                    .append(lateDays).append(';')
                    .append(rawGrade).append(';')
                    .append(penaltyPercent).append(';')
                    .append(note).append('\n');
        }

        return ResponseEntity.ok()
                .header("Content-Type", "text/csv; charset=UTF-8")
                .header("Content-Disposition", "attachment; filename=\"notes-kilasy.csv\"")
                .body(csv.toString());
    }
}
