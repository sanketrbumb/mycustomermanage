-- ============================================================================
-- Read-only Preflight Report: Cross-Tenant Data Integrity Audit
-- Run against the target database BEFORE applying V23__composite_tenant_foreign_keys.sql
-- Any row returned with mismatch_count > 0 must be remediated before V23 runs.
-- ============================================================================

SELECT 'appointments.customer_id' AS relation, COUNT(*) AS mismatch_count
FROM appointments a JOIN customers c ON c.id = a.customer_id WHERE a.tenant_id <> c.tenant_id
UNION ALL
SELECT 'appointments.resource_id', COUNT(*)
FROM appointments a JOIN resources r ON r.id = a.resource_id WHERE a.tenant_id <> r.tenant_id
UNION ALL
SELECT 'appointments.staff_resource_id', COUNT(*)
FROM appointments a JOIN users u ON u.id = a.staff_resource_id WHERE a.tenant_id <> u.tenant_id
UNION ALL
SELECT 'appointments.staff_id', COUNT(*)
FROM appointments a JOIN users u ON u.id = a.staff_id WHERE a.tenant_id <> u.tenant_id
UNION ALL
SELECT 'appointments.location_id', COUNT(*)
FROM appointments a JOIN locations l ON l.id = a.location_id WHERE a.tenant_id <> l.tenant_id
UNION ALL
SELECT 'appointments.visit_type_id', COUNT(*)
FROM appointments a JOIN visit_types vt ON vt.id = a.visit_type_id WHERE a.tenant_id <> vt.tenant_id
UNION ALL
SELECT 'appointments.visit_status_id', COUNT(*)
FROM appointments a JOIN visit_statuses vs ON vs.id = a.visit_status_id WHERE a.tenant_id <> vs.tenant_id
UNION ALL
SELECT 'appointments.invoice_id', COUNT(*)
FROM appointments a JOIN invoices i ON i.id = a.invoice_id WHERE a.tenant_id <> i.tenant_id
UNION ALL
SELECT 'invoices.customer_id', COUNT(*)
FROM invoices i JOIN customers c ON c.id = i.customer_id WHERE i.tenant_id <> c.tenant_id
UNION ALL
SELECT 'invoices.appointment_id', COUNT(*)
FROM invoices i JOIN appointments a ON a.id = i.appointment_id WHERE i.tenant_id <> a.tenant_id
UNION ALL
SELECT 'invoices.location_id', COUNT(*)
FROM invoices i JOIN locations l ON l.id = i.location_id WHERE i.tenant_id <> l.tenant_id
UNION ALL
SELECT 'payments.customer_id', COUNT(*)
FROM payments p JOIN customers c ON c.id = p.customer_id WHERE p.tenant_id <> c.tenant_id
UNION ALL
SELECT 'payments.appointment_id', COUNT(*)
FROM payments p JOIN appointments a ON a.id = p.appointment_id WHERE p.tenant_id <> a.tenant_id
UNION ALL
SELECT 'refunds.payment_id', COUNT(*)
FROM refunds r JOIN payments p ON p.id = r.payment_id WHERE r.tenant_id <> p.tenant_id
UNION ALL
SELECT 'resource_schedules.location_id', COUNT(*)
FROM resource_schedules rs JOIN locations l ON l.id = rs.location_id WHERE rs.tenant_id <> l.tenant_id
UNION ALL
SELECT 'resource_schedules.entity_id', COUNT(*)
FROM resource_schedules rs
WHERE (rs.entity_type = 'RESOURCE' AND NOT EXISTS (SELECT 1 FROM resources r WHERE r.id = rs.entity_id AND r.tenant_id = rs.tenant_id))
   OR (rs.entity_type = 'STAFF'    AND NOT EXISTS (SELECT 1 FROM users u     WHERE u.id = rs.entity_id AND u.tenant_id = rs.tenant_id))
UNION ALL
SELECT 'resources.location_id', COUNT(*)
FROM resources r JOIN locations l ON l.id = r.location_id WHERE r.tenant_id <> l.tenant_id
UNION ALL
SELECT 'visit_types.charge_code_id', COUNT(*)
FROM visit_types vt JOIN charge_codes cc ON cc.id = vt.charge_code_id WHERE vt.tenant_id <> cc.tenant_id
UNION ALL
SELECT 'users.location_id', COUNT(*)
FROM users u JOIN locations l ON l.id = u.location_id WHERE u.tenant_id <> l.tenant_id
UNION ALL
SELECT 'invoice_line_items.charge_code_id', COUNT(*)
FROM invoice_line_items li JOIN invoices i ON i.id = li.invoice_id JOIN charge_codes cc ON cc.id = li.charge_code_id
WHERE i.tenant_id <> cc.tenant_id
UNION ALL
SELECT 'payment_invoice_links', COUNT(*)
FROM payment_invoice_links pil JOIN payments p ON p.id = pil.payment_id JOIN invoices i ON i.id = pil.invoice_id
WHERE p.tenant_id <> i.tenant_id
UNION ALL
SELECT 'appointment_notes.appointment_id', COUNT(*)
FROM appointment_notes an JOIN appointments a ON a.id = an.appointment_id WHERE an.tenant_id <> a.tenant_id
UNION ALL
SELECT 'appt_charges.appointment_id', COUNT(*)
FROM appt_charges ac JOIN appointments a ON a.id = ac.appointment_id WHERE ac.tenant_id <> a.tenant_id
UNION ALL
SELECT 'customer_pictures.customer_id', COUNT(*)
FROM customer_pictures cp JOIN customers c ON c.id = cp.customer_id WHERE cp.tenant_id <> c.tenant_id;
