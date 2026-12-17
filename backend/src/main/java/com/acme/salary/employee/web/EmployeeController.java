package com.acme.salary.employee.web;

import java.net.URI;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;

import com.acme.salary.employee.application.EmployeeValidationException;
import com.acme.salary.employee.application.EditEmployee;
import com.acme.salary.employee.application.GetEmployee;
import com.acme.salary.employee.application.GetSalaryHistory;
import com.acme.salary.employee.application.RegisterEmployee;
import com.acme.salary.employee.application.ReviseSalary;
import com.acme.salary.employee.application.SearchEmployees;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/employees")
class EmployeeController {

    private final RegisterEmployee registerEmployee;
    private final GetEmployee getEmployee;
    private final SearchEmployees searchEmployees;
    private final ReviseSalary reviseSalary;
    private final GetSalaryHistory getSalaryHistory;
    private final EditEmployee editEmployee;

    EmployeeController(RegisterEmployee registerEmployee, GetEmployee getEmployee,
                       SearchEmployees searchEmployees, ReviseSalary reviseSalary, GetSalaryHistory getSalaryHistory,
                       EditEmployee editEmployee) {
        this.registerEmployee = registerEmployee;
        this.getEmployee = getEmployee;
        this.searchEmployees = searchEmployees;
        this.reviseSalary = reviseSalary;
        this.getSalaryHistory = getSalaryHistory;
        this.editEmployee = editEmployee;
    }

    @GetMapping
    PageResponse<EmployeeResponse> search(@ModelAttribute SearchEmployees.Request request) {
        return PageResponse.from(searchEmployees.search(request), EmployeeResponse::from);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    ResponseEntity<EmployeeResponse> register(@RequestBody RegisterEmployeeRequest request, Principal principal) {
        var employee = registerEmployee.register(request.toRegistration(), principal.getName());
        return ResponseEntity.created(URI.create("/api/v1/employees/" + employee.id()))
                .body(EmployeeResponse.from(employee));
    }

    @GetMapping("/{id}")
    EmployeeResponse get(@PathVariable("id") String id) {
        return EmployeeResponse.from(getEmployee.get(parseId(id)));
    }

    @PutMapping(path = "/{id}/profile", consumes = MediaType.APPLICATION_JSON_VALUE)
    EmployeeResponse edit(@PathVariable("id") String id, @RequestBody EditEmployeeRequest request) {
        return EmployeeResponse.from(editEmployee.edit(request.toCommand(parseId(id))));
    }

    @PostMapping(path = "/{id}/salary-revisions", consumes = MediaType.APPLICATION_JSON_VALUE)
    EmployeeResponse reviseSalary(@PathVariable("id") String id, @RequestBody ReviseSalaryRequest request,
                                  Principal principal) {
        return EmployeeResponse.from(reviseSalary.revise(request.toCommand(parseId(id)), principal.getName()));
    }

    @GetMapping("/{id}/salary-history")
    PageResponse<SalaryHistoryResponse> salaryHistory(
            @PathVariable("id") String id,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "size", required = false) String size) {
        return PageResponse.from(getSalaryHistory.get(parseId(id), page, size), SalaryHistoryResponse::from);
    }

    private static UUID parseId(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Return the same field error for malformed and noncanonical UUIDs.
        }
        throw new EmployeeValidationException(Map.of("id", "Employee ID must be a valid UUID"));
    }
}
