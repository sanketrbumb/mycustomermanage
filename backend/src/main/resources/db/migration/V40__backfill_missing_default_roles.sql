-- V40: Ensure every existing tenant has default built-in RBAC roles seeded.
-- Only targets tenants with 0 rows in roles so customized/renamed role setups remain untouched.

INSERT INTO roles (tenant_id, name, description, system_role)
SELECT t.id,
       d.name,
       d.description,
       TRUE
FROM tenants t
CROSS JOIN (
    VALUES
        ('SUPER_ADMIN', 'Full access to all features, settings, and billing.'),
        ('MANAGER',     'Day-to-day operations: scheduling, billing, customers. Cannot manage staff or settings.'),
        ('STAFF',       'Appointment booking and patient lookup. Read-only access.')
) AS d(name, description)
WHERE NOT EXISTS (
    SELECT 1 FROM roles existing WHERE existing.tenant_id = t.id
)
ON CONFLICT (tenant_id, name) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_name)
SELECT r.id, p.perm
FROM roles r
CROSS JOIN (
    VALUES
        ('SCHEDULE_VIEW'),
        ('APPOINTMENT_VIEW_ANY'), ('APPOINTMENT_VIEW_OWN'), ('APPOINTMENT_CREATE'),
        ('APPOINTMENT_EDIT_ANY'), ('APPOINTMENT_EDIT_OWN'), ('APPOINTMENT_CANCEL'),
        ('BILLING_VIEW'), ('INVOICE_CREATE'), ('INVOICE_VOID'),
        ('PAYMENT_COLLECT'), ('PAYMENT_COLLECT_OWN'), ('REFUND_ISSUE'),
        ('CUSTOMER_VIEW'), ('CUSTOMER_CREATE'), ('CUSTOMER_EDIT'),
        ('USER_VIEW'), ('USER_CREATE'), ('USER_EDIT'), ('USER_DEACTIVATE'),
        ('RESOURCE_MANAGE'), ('LOCATION_MANAGE'), ('VISIT_TYPE_MANAGE'),
        ('LIBRARY_VIEW'), ('LIBRARY_MANAGE'),
        ('REPORT_VIEW'),
        ('SETTINGS_VIEW'), ('SETTINGS_EDIT'),
        ('SUBSCRIPTION_MANAGE'),
        ('MODIFY_MENUS')
) AS p(perm)
WHERE r.name = 'SUPER_ADMIN'
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions rp WHERE rp.role_id = r.id
  )
ON CONFLICT (role_id, permission_name) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_name)
SELECT r.id, p.perm
FROM roles r
CROSS JOIN (
    VALUES
        ('SCHEDULE_VIEW'),
        ('APPOINTMENT_VIEW_ANY'), ('APPOINTMENT_CREATE'), ('APPOINTMENT_EDIT_ANY'), ('APPOINTMENT_CANCEL'),
        ('BILLING_VIEW'), ('INVOICE_CREATE'), ('INVOICE_VOID'),
        ('PAYMENT_COLLECT'), ('REFUND_ISSUE'),
        ('CUSTOMER_VIEW'), ('CUSTOMER_CREATE'), ('CUSTOMER_EDIT'),
        ('USER_VIEW'),
        ('LIBRARY_VIEW'),
        ('REPORT_VIEW'),
        ('SETTINGS_VIEW'),
        ('MODIFY_MENUS')
) AS p(perm)
WHERE r.name = 'MANAGER'
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions rp WHERE rp.role_id = r.id
  )
ON CONFLICT (role_id, permission_name) DO NOTHING;

INSERT INTO role_permissions (role_id, permission_name)
SELECT r.id, p.perm
FROM roles r
CROSS JOIN (
    VALUES
        ('SCHEDULE_VIEW'),
        ('APPOINTMENT_VIEW_OWN'), ('APPOINTMENT_CREATE'), ('APPOINTMENT_EDIT_OWN'),
        ('PAYMENT_COLLECT_OWN'),
        ('CUSTOMER_VIEW'), ('CUSTOMER_CREATE')
) AS p(perm)
WHERE r.name = 'STAFF'
  AND NOT EXISTS (
      SELECT 1 FROM role_permissions rp WHERE rp.role_id = r.id
  )
ON CONFLICT (role_id, permission_name) DO NOTHING;

UPDATE users
SET role_name = role::text
WHERE role_name IS NULL;
