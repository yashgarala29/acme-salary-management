# Employee salary management

HR staff manage gross salaries for up to 10,000 employees across multiple countries. They can add and edit employee records, record each employee’s current gross annual salary, and browse a paginated directory filtered by country. Each record shows the employee’s name, country, amount, and currency. Payroll execution, statutory deductions, and currency conversion are outside this milestone.

Angular calls a Java 20 Spring Boot REST API backed by SQLite. The API validates employee and salary inputs and paginates on the server. SQLite stores country and currency separately using ISO codes. Java uses `BigDecimal` and SQLite stores integer minor units for exact amounts. The directory defaults to `employeeCode ASC` and indexes country, department, and employee code together for combined filters.

Verify that HR can create and update an employee, retrieve the saved salary in its recorded currency, and filter and page through 10,000 synthetic employees across multiple countries without duplicated or missing rows in an unchanged dataset. Use synthetic salaries for demonstrations.
