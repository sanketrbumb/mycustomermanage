package com.yourowncrm.diagnosis;

import com.yourowncrm.diagnosis.DiagnosisDtos.*;
import com.yourowncrm.exception.BusinessException;
import com.yourowncrm.exception.ResourceNotFoundException;
import com.yourowncrm.model.Appointment;
import com.yourowncrm.model.AppointmentNotes;
import com.yourowncrm.repository.AppointmentNotesRepository;
import com.yourowncrm.repository.AppointmentRepository;
import com.yourowncrm.security.JwtTokenProvider;
import com.yourowncrm.security.Permission;
import com.yourowncrm.security.PermissionService;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api")
public class DiagnosisController {
    private final DiagnosisSearchService searchService;
    private final JwtTokenProvider jwt;
    private final AppointmentRepository appointments;
    private final AppointmentNotesRepository notes;
    private final PermissionService permissions;
    private final JdbcTemplate jdbc;

    public DiagnosisController(DiagnosisSearchService searchService, JwtTokenProvider jwt,
            AppointmentRepository appointments, AppointmentNotesRepository notes,
            PermissionService permissions, JdbcTemplate jdbc) {
        this.searchService = searchService;
        this.jwt = jwt;
        this.appointments = appointments;
        this.notes = notes;
        this.permissions = permissions;
        this.jdbc = jdbc;
    }

    @GetMapping("/diagnoses/search")
    @PreAuthorize("isAuthenticated()")
    public SearchResponse search(@RequestHeader("Authorization") String token,
            @RequestParam("q") String q, @RequestParam("appointmentId") Long appointmentId,
            @RequestParam(defaultValue = "10") int limit) {
        String raw = token.substring(7);
        UUID tenantId = jwt.getTenantId(raw);
        Long userId = jwt.getUserId(raw);
        Appointment appointment = requireAppointment(tenantId, appointmentId);
        assertAccess(tenantId, userId, appointment, true);
        return searchService.search(q, limit, tenantId, appointment.getApptDate());
    }


    @GetMapping("/diagnoses/aliases")
    @PreAuthorize("hasAuthority('LIBRARY_VIEW') or hasAuthority('LIBRARY_MANAGE')")
    public List<AliasView> getAliases(@RequestHeader("Authorization") String token) {
        UUID tenantId = jwt.getTenantId(token.substring(7));
        return jdbc.query("""
            SELECT a.id, a.display_alias, a.code, c.display_code, c.short_description,
                   a.alias_type, a.requires_context, a.review_status
            FROM diagnosis_alias a JOIN icd10_code_reference c ON c.code=a.code
            WHERE a.tenant_id IS NULL OR a.tenant_id=?
            ORDER BY a.display_alias, a.code
            """, (rs, row) -> new AliasView(rs.getLong("id"), rs.getString("display_alias"),
                rs.getString("code"), rs.getString("display_code"), rs.getString("short_description"),
                rs.getString("alias_type"), rs.getBoolean("requires_context"), rs.getString("review_status")), tenantId);
    }

    @PostMapping("/diagnoses/aliases")
    @PreAuthorize("hasAuthority('LIBRARY_MANAGE')")
    public AliasView createAlias(@RequestHeader("Authorization") String token, @RequestBody AliasRequest request) {
        UUID tenantId = jwt.getTenantId(token.substring(7));
        if (request == null || request.alias() == null || request.alias().isBlank()
                || request.code() == null || request.code().isBlank()) {
            throw new BusinessException("Alias and ICD-10 code are required.");
        }
        String normalized = request.alias().trim().toLowerCase(java.util.Locale.ROOT).replaceAll("\\s+", " ");
        if (normalized.length() > 180) throw new BusinessException("Alias must be 180 characters or fewer.");
        String code = request.code().replace(".", "").trim().toUpperCase(java.util.Locale.ROOT);
        Integer exists = jdbc.queryForObject("SELECT count(*) FROM icd10_code_reference WHERE code=? AND source_fiscal_year='FY2027'", Integer.class, code);
        if (exists == null || exists == 0) throw new BusinessException("Unknown or inactive FY2027 ICD-10 code: " + code);
        String aliasType = request.aliasType() == null || request.aliasType().isBlank() ? "SYNONYM"
                : request.aliasType().trim().toUpperCase(java.util.Locale.ROOT);
        if (!aliasType.matches("[A-Z_]{2,40}")) throw new BusinessException("Invalid alias type.");
        jdbc.update("""
            INSERT INTO diagnosis_alias (tenant_id, normalized_alias, display_alias, code, alias_type,
                match_scope, requires_context, review_status, notes)
            VALUES (?, ?, ?, ?, ?, 'candidate_only', ?, 'APPROVED', ?)
            ON CONFLICT DO NOTHING
            """, tenantId, normalized, request.alias().trim(), code, aliasType, request.requiresContext(), request.notes());
        return jdbc.queryForObject("""
            SELECT a.id, a.display_alias, a.code, c.display_code, c.short_description,
                   a.alias_type, a.requires_context, a.review_status
            FROM diagnosis_alias a JOIN icd10_code_reference c ON c.code=a.code
            WHERE a.tenant_id=? AND a.normalized_alias=? AND a.code=?
            """, (rs, row) -> new AliasView(rs.getLong("id"), rs.getString("display_alias"),
                rs.getString("code"), rs.getString("display_code"), rs.getString("short_description"),
                rs.getString("alias_type"), rs.getBoolean("requires_context"), rs.getString("review_status")), tenantId, normalized, code);
    }

    @GetMapping("/appointments/{appointmentId}/diagnoses")
    @PreAuthorize("hasAnyAuthority('SCHEDULE_VIEW','APPOINTMENT_VIEW_ANY','APPOINTMENT_VIEW_OWN')")
    public List<SelectedDiagnosis> getSelected(@RequestHeader("Authorization") String token,
            @PathVariable Long appointmentId) {
        String raw = token.substring(7);
        UUID tenantId = jwt.getTenantId(raw);
        Long userId = jwt.getUserId(raw);
        Appointment appointment = requireAppointment(tenantId, appointmentId);
        assertAccess(tenantId, userId, appointment, true);
        Long customerId = appointment.getCustomer().getId();
        return fetchSelected(tenantId, appointmentId, customerId);
    }

    @PutMapping("/appointments/{appointmentId}/diagnoses")
    @Transactional
    @PreAuthorize("hasAnyAuthority('APPOINTMENT_EDIT_ANY','APPOINTMENT_EDIT_OWN')")
    public List<SelectedDiagnosis> saveSelected(@RequestHeader("Authorization") String token,
            @PathVariable Long appointmentId, @RequestBody List<SelectedDiagnosisRequest> requested) {
        String raw = token.substring(7);
        UUID tenantId = jwt.getTenantId(raw);
        Long userId = jwt.getUserId(raw);
        Appointment appointment = requireAppointment(tenantId, appointmentId);
        assertAccess(tenantId, userId, appointment, false);
        Long customerId = appointment.getCustomer().getId();
        AppointmentNotes note = notes.findByAppointmentIdAndTenantIdAndCustomerId(appointmentId, tenantId, customerId)
                .orElseThrow(() -> new BusinessException("Save the visit note before adding structured diagnoses."));

        jdbc.update("DELETE FROM appointment_note_diagnoses WHERE tenant_id=? AND appointment_id=? AND appointment_note_id=?",
                tenantId, appointmentId, note.getId());
        if (requested != null) {
            if (requested.size() > 30) throw new BusinessException("A maximum of 30 diagnoses can be attached to one visit note.");
            for (SelectedDiagnosisRequest item : requested) {
                if (item == null || item.code() == null || item.code().isBlank()) continue;
                String code = item.code().replace(".", "").trim().toUpperCase(java.util.Locale.ROOT);
                Integer exists = jdbc.queryForObject("""
                    SELECT count(*) FROM icd10_code_reference
                    WHERE code=? AND start_date <= ? AND (expiry_date IS NULL OR expiry_date >= ?)
                    """, Integer.class, code, appointment.getApptDate(), appointment.getApptDate());
                if (exists == null || exists == 0) throw new BusinessException(
                        "ICD-10 code " + code + " is not valid on the visit date " + appointment.getApptDate() + ".");
                jdbc.update("""
                    INSERT INTO appointment_note_diagnoses
                      (tenant_id, appointment_id, appointment_note_id, customer_id, code,
                       description_snapshot, original_text, match_type, source_fiscal_year, is_chronic, selected_by)
                    SELECT ?, ?, ?, ?, c.code, c.long_description, ?, ?, 'FY2027', c.is_chronic, ?
                    FROM icd10_code_reference c WHERE c.code=?
                    ON CONFLICT (tenant_id, appointment_note_id, code) DO UPDATE SET
                      original_text=EXCLUDED.original_text, match_type=EXCLUDED.match_type,
                      is_chronic=EXCLUDED.is_chronic,
                      selected_by=EXCLUDED.selected_by, selected_at=now()
                    """, tenantId, appointmentId, note.getId(), customerId,
                        item.originalText(), safeMatchType(item.matchType()), userId, code);
            }
        }
        return fetchSelected(tenantId, appointmentId, customerId);
    }

    private List<SelectedDiagnosis> fetchSelected(UUID tenantId, Long appointmentId, Long customerId) {
        return jdbc.query("""
            SELECT d.id, d.code, c.display_code, c.short_description, c.long_description,
                   d.original_text, d.match_type, d.selected_at,
                   COALESCE(d.is_chronic, c.is_chronic, FALSE) AS is_chronic
            FROM appointment_note_diagnoses d
            JOIN icd10_code_reference c ON c.code=d.code
            WHERE d.tenant_id=? AND d.appointment_id=? AND d.customer_id=?
            ORDER BY d.selected_at, d.id
            """, (rs, row) -> new SelectedDiagnosis(rs.getLong("id"), rs.getString("code"),
                rs.getString("display_code"), rs.getString("short_description"), rs.getString("long_description"),
                rs.getString("original_text"), rs.getString("match_type"), rs.getTimestamp("selected_at").toInstant(),
                rs.getBoolean("is_chronic")),
                tenantId, appointmentId, customerId);
    }

    private String safeMatchType(String type) {
        if (type == null) return "DESCRIPTION";
        return switch (type.toUpperCase(java.util.Locale.ROOT)) {
            case "ALIAS", "DESCRIPTION", "CODE", "MANUAL" -> type.toUpperCase(java.util.Locale.ROOT);
            default -> "DESCRIPTION";
        };
    }

    private Appointment requireAppointment(UUID tenantId, Long id) {
        return appointments.findByIdAndTenantId(id, tenantId)
                .orElseThrow(() -> new ResourceNotFoundException("Appointment", id));
    }

    private void assertAccess(UUID tenantId, Long userId, Appointment a, boolean view) {
        if (view && permissions.has(tenantId, userId, Permission.SCHEDULE_VIEW)) return;
        Permission any = view ? Permission.APPOINTMENT_VIEW_ANY : Permission.APPOINTMENT_EDIT_ANY;
        Permission own = view ? Permission.APPOINTMENT_VIEW_OWN : Permission.APPOINTMENT_EDIT_OWN;
        if (permissions.has(tenantId, userId, any)) return;
        permissions.require(tenantId, userId, own);
        boolean ownAppointment = (a.getStaff() != null && userId.equals(a.getStaff().getId()))
                || (a.getStaffResource() != null && userId.equals(a.getStaffResource().getId()));
        if (!ownAppointment) throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Permission denied: own appointments only");
    }
}
