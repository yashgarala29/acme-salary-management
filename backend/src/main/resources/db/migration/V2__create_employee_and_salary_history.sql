CREATE TABLE department (
    code TEXT PRIMARY KEY CHECK (length(code) BETWEEN 1 AND 24 AND code NOT GLOB '*[^A-Z0-9-]*'),
    name TEXT NOT NULL UNIQUE CHECK (length(trim(name)) BETWEEN 1 AND 80)
) STRICT;

INSERT INTO department (code, name)
VALUES ('ENG', 'Engineering'), ('OPS', 'Operations'), ('SALES', 'Sales');

CREATE TABLE employee (
    id TEXT PRIMARY KEY CHECK (length(id) = 36),
    employee_code TEXT NOT NULL UNIQUE CHECK (
        length(employee_code) BETWEEN 1 AND 20
        AND instr(employee_code, char(0)) = 0
        AND employee_code NOT GLOB '*[^A-Z0-9-]*'
    ),
    display_name TEXT NOT NULL CHECK (
        length(display_name) BETWEEN 1 AND 100 AND length(trim(display_name)) > 0
        AND instr(display_name, char(0)) = 0
    ),
    country_code TEXT NOT NULL CHECK (country_code IN ('IN', 'US', 'GB')),
    department_code TEXT NOT NULL REFERENCES department (code),
    currency TEXT NOT NULL CHECK (currency IN ('INR', 'USD', 'GBP')),
    annual_salary_minor INTEGER NOT NULL CHECK (annual_salary_minor BETWEEN 1 AND 9999999999999999),
    version INTEGER NOT NULL CHECK (version >= 1),
    created_at TEXT NOT NULL CHECK (length(created_at) > 0),
    updated_at TEXT NOT NULL CHECK (length(updated_at) > 0)
) STRICT;

CREATE TABLE salary_change (
    employee_id TEXT NOT NULL REFERENCES employee (id),
    version INTEGER NOT NULL CHECK (version >= 1),
    previous_salary_minor INTEGER,
    new_salary_minor INTEGER NOT NULL CHECK (new_salary_minor BETWEEN 1 AND 9999999999999999),
    currency TEXT NOT NULL CHECK (currency IN ('INR', 'USD', 'GBP')),
    reason TEXT NOT NULL CHECK (length(trim(reason)) BETWEEN 1 AND 240),
    changed_by TEXT NOT NULL CHECK (length(trim(changed_by)) BETWEEN 1 AND 100),
    changed_at TEXT NOT NULL CHECK (length(changed_at) > 0),
    PRIMARY KEY (employee_id, version),
    CHECK (
        (version = 1 AND previous_salary_minor IS NULL)
        OR (version > 1 AND previous_salary_minor IS NOT NULL
            AND previous_salary_minor BETWEEN 1 AND 9999999999999999)
    )
) STRICT;
