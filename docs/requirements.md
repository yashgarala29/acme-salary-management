# ACME salary management | One-page requirements draft

**User and goal.** ACME’s HR manager maintains salaries for 10,000 employees across several countries in spreadsheets. The web app should let the manager find an employee, record a salary change, and answer a pay question using the updated data.

**Proposed first release.** The manager signs in, searches employees by name or employee code, and filters by country or department. They can register an employee with a starting salary, view the current salary and change history, and correct or revise the salary with a reason. Each employee has one gross annual base salary in a specified currency. Changes take effect immediately. The pay report answers “How many employees are in this group?”, “What is their total annual base pay?” and “What are the minimum, average, and maximum salaries?” The report shows a separate row for each currency and supports the same country and department filters.

**Acceptance example.** Two employees in India earn INR 600,000 and INR 900,000. HR revises the first salary to INR 720,000. The directory shows the new amount, history retains the change, and the India report shows two employees, INR 1,620,000 total and INR 810,000 average. Adding a US employee on USD leaves those INR figures unchanged.

**Scope boundaries and reasons.** Payroll, tax, bonuses and benefits require compensation rules beyond the brief. Currency conversion requires an agreed rate source and valuation date. Spreadsheet import requires a sample file and rules for matching existing employees. Future-dated changes, employee transfers and departures introduce lifecycle rules. Defer these features in the proposed release. Use synthetic records for the assessment.

**Delivery.** Provide deployed Java/Spring Boot and Angular software with relational persistence, a repeatable 10,000-employee seed, fast deterministic unit tests, incremental Git history, and a video demo. Record significant design choices and how agentic AI output was checked.

**Confirm before building.** Is annual base salary the intended measure? Which pay questions matter most, and are per-currency results sufficient? Does HR need historical or scheduled effective dates, spreadsheet import, or employee lifecycle changes? Is one HR reviewer account suitable for the demo? Record Incubyte’s answers and revise this draft before the first implementation commit.
