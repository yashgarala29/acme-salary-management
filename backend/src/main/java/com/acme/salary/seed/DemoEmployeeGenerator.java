package com.acme.salary.seed;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;

import com.acme.salary.employee.domain.AnnualSalary;
import com.acme.salary.employee.domain.Employee;
import com.acme.salary.employee.domain.SupportedCountry;
import com.acme.salary.employee.domain.SupportedCurrency;
import org.springframework.stereotype.Component;

/**
 * Generates a deterministic 10,000-employee synthetic dataset across India, US, and UK.
 */
@Component
public class DemoEmployeeGenerator {

    public static final int DEFAULT_EMPLOYEE_COUNT = 10_000;

    private static final long BASE_SEED = 0x5EED_ACE0_2026L;
    private static final long INDEX_MIX = 0x9E37_79B9_7F4A_7C15L;
    private static final Instant BASE_TIMESTAMP = Instant.parse("2026-01-01T00:00:00Z");
    private static final long[] FRACTIONAL_CENTS = {0L, 0L, 25L, 50L, 75L, 10L, 33L, 67L, 99L};

    private static final List<Segment> SEGMENTS = List.of(
            new Segment(SupportedCountry.IN, SupportedCurrency.INR, "ENG", 2_500, 60_000_000L, 500_000_000L),
            new Segment(SupportedCountry.IN, SupportedCurrency.INR, "OPS", 1_500, 30_000_000L, 200_000_000L),
            new Segment(SupportedCountry.IN, SupportedCurrency.INR, "SALES", 1_000, 40_000_000L, 300_000_000L),
            new Segment(SupportedCountry.US, SupportedCurrency.USD, "ENG", 1_500, 7_000_000L, 25_000_000L),
            new Segment(SupportedCountry.US, SupportedCurrency.USD, "OPS", 900, 4_000_000L, 13_000_000L),
            new Segment(SupportedCountry.US, SupportedCurrency.USD, "SALES", 600, 5_000_000L, 18_000_000L),
            new Segment(SupportedCountry.GB, SupportedCurrency.GBP, "ENG", 1_000, 4_000_000L, 15_000_000L),
            new Segment(SupportedCountry.GB, SupportedCurrency.GBP, "OPS", 600, 2_500_000L, 9_000_000L),
            new Segment(SupportedCountry.GB, SupportedCurrency.GBP, "SALES", 400, 3_000_000L, 12_000_000L)
    );

    private static final List<String> IN_FIRST_NAMES = List.of(
            "Aarav", "Riya", "Karan", "Priya", "Neha", "Vivaan", "Ananya", "Rohan", "Ishaan", "Meera",
            "Aditya", "Kavya", "Siddharth", "Diya", "Arjun", "Pooja", "Nikhil", "Sneha", "Rahul", "Tanvi",
            "Dev", "Shruti", "Vikram", "Nandini", "Pranav");
    private static final List<String> IN_LAST_NAMES = List.of(
            "Patel", "Sharma", "Mehta", "Shah", "Desai", "Verma", "Gupta", "Nair", "Iyer", "Rao",
            "Joshi", "Kulkarni", "Reddy", "Malhotra", "Kapoor", "Bhat", "Menon", "Choudhary", "Agarwal", "Banerjee",
            "Chatterjee", "Sinha", "Bansal", "Saxena", "Chawla");

    private static final List<String> US_FIRST_NAMES = List.of(
            "Daniel", "Olivia", "James", "Amelia", "Ethan", "Sophia", "Liam", "Ava", "Noah", "Mia",
            "Lucas", "Harper", "Mason", "Evelyn", "Logan", "Abigail", "Benjamin", "Ella", "Henry", "Grace",
            "Samuel", "Chloe", "Nathan", "Hannah", "Caleb");
    private static final List<String> US_LAST_NAMES = List.of(
            "Carter", "Thompson", "Wilson", "Taylor", "Anderson", "Miller", "Davis", "Garcia", "Martinez", "Robinson",
            "Clark", "Rodriguez", "Lewis", "Lee", "Walker", "Hall", "Allen", "Young", "King", "Wright",
            "Scott", "Torres", "Nguyen", "Hill", "Adams");

    private static final List<String> GB_FIRST_NAMES = List.of(
            "George", "Amelia", "Oliver", "Isla", "Harry", "Olivia", "Jack", "Emily", "Charlie", "Poppy",
            "Arthur", "Ava", "Leo", "Sophia", "Oscar", "Freya", "Theo", "Charlotte", "Alfie", "Grace",
            "Freddie", "Daisy", "Henry", "Evie", "Edward");
    private static final List<String> GB_LAST_NAMES = List.of(
            "Taylor", "Anderson", "Wilson", "Thompson", "Smith", "Jones", "Williams", "Brown", "Davies", "Evans",
            "Thomas", "Roberts", "Johnson", "Walker", "Wright", "White", "Edwards", "Hughes", "Green", "Hall",
            "Wood", "Harris", "Martin", "Clarke", "Turner");

    public List<Employee> generateAll() {
        var result = new ArrayList<Employee>(DEFAULT_EMPLOYEE_COUNT);
        int index = 1;
        for (Segment segment : SEGMENTS) {
            for (int offset = 0; offset < segment.count(); offset++) {
                result.add(generateEmployee(index, segment));
                index++;
            }
        }
        return List.copyOf(result);
    }

    public static UUID deterministicUuid(String employeeCode) {
        return UUID.nameUUIDFromBytes(("acme-demo-employee:" + employeeCode).getBytes(StandardCharsets.UTF_8));
    }

    public static String employeeCodeFor(int index) {
        if (index < 1 || index > DEFAULT_EMPLOYEE_COUNT) {
            throw new IllegalArgumentException("Demo employee index must be between 1 and " + DEFAULT_EMPLOYEE_COUNT);
        }
        return "DEMO-%05d".formatted(index);
    }

    private static Employee generateEmployee(int index, Segment segment) {
        String employeeCode = employeeCodeFor(index);
        UUID id = deterministicUuid(employeeCode);
        var random = new SplittableRandom(BASE_SEED ^ (index * INDEX_MIX));

        String displayName = generateName(segment.country(), random);
        AnnualSalary salary = generateSalary(index, segment, random);
        Instant createdAt = BASE_TIMESTAMP.plusSeconds(index);
        return new Employee(
                id,
                employeeCode,
                displayName,
                segment.country().code(),
                segment.department(),
                salary,
                1,
                createdAt,
                createdAt);
    }

    private static String generateName(SupportedCountry country, SplittableRandom random) {
        List<String> firstNames;
        List<String> lastNames;
        switch (country) {
            case IN -> {
                firstNames = IN_FIRST_NAMES;
                lastNames = IN_LAST_NAMES;
            }
            case US -> {
                firstNames = US_FIRST_NAMES;
                lastNames = US_LAST_NAMES;
            }
            case GB -> {
                firstNames = GB_FIRST_NAMES;
                lastNames = GB_LAST_NAMES;
            }
            default -> throw new IllegalStateException("Unsupported demo country: " + country);
        }
        String first = firstNames.get(random.nextInt(firstNames.size()));
        String last = lastNames.get(random.nextInt(lastNames.size()));
        return first + " " + last;
    }

    private static AnnualSalary generateSalary(int index, Segment segment, SplittableRandom random) {
        long minWhole = segment.minMinorUnits() / 100L;
        long maxWhole = segment.maxMinorUnits() / 100L;
        long minorUnits;
        if (index % 10 == 0) {
            int bucket = random.nextInt(8);
            long whole = minWhole + ((maxWhole - minWhole) * bucket) / 7L;
            long cents = (index % 20 == 0 || whole == maxWhole) ? 0L : 50L;
            minorUnits = whole * 100L + cents;
        } else {
            long whole = random.nextLong(minWhole, maxWhole + 1L);
            long cents = (whole == maxWhole)
                    ? 0L
                    : FRACTIONAL_CENTS[random.nextInt(FRACTIONAL_CENTS.length)];
            minorUnits = whole * 100L + cents;
        }
        return AnnualSalary.fromMinorUnits(minorUnits, segment.currency().code());
    }

    private record Segment(
            SupportedCountry country,
            SupportedCurrency currency,
            String department,
            int count,
            long minMinorUnits,
            long maxMinorUnits) {}
}
