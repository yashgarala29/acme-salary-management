CREATE INDEX employee_country_department_code_idx
    ON employee (country_code, department_code, employee_code);

CREATE INDEX employee_currency_salary_code_idx
    ON employee (currency, annual_salary_minor, employee_code);
