package com.acme.salary.employee.web;

import java.net.URI;
import java.security.Principal;
import java.util.Map;
import java.util.UUID;

import com.acme.salary.employee.application.EmployeeValidationException;
import com.acme.salary.employee.application.GetEmployee;
import com.acme.salary.employee.application.RegisterEmployee;
import com.acme.salary.employee.application.ReviseSalary;
import com.acme.salary.employee.application.SearchEmployees;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/employees")
class EmployeeController {

    private final RegisterEmployee registerEmployee;
    private final GetEmployee getEmployee;
    private final SearchEmployees searchEmployees;
    private final ReviseSalary reviseSalary;

    EmployeeController(RegisterEmployee registerEmployee, GetEmployee getEmployee,
                       SearchEmployees searchEmployees, ReviseSalary reviseSalary) {
        this.registerEmployee = registerEmployee;
        this.getEmployee = getEmployee;
        this.searchEmployees = searchEmployees;
        this.reviseSalary = reviseSalary;
    }

    @GetMapping
    EmployeePageResponse search(@ModelAttribute SearchEmployees.Request request) {
        return EmployeePageResponse.from(searchEmployees.search(request));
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

    @PostMapping(path = "/{id}/salary-revisions", consumes = MediaType.APPLICATION_JSON_VALUE)
    EmployeeResponse reviseSalary(@PathVariable("id") String id, @RequestBody ReviseSalaryRequest request,
                                  Principal principal) {
        return EmployeeResponse.from(reviseSalary.revise(request.toCommand(parseId(id)), principal.getName()));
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
