# Airline Management System

A Java application for managing **flights, passengers and seat bookings**, backed by MySQL. It handles route search, seat selection with a live seat map, booking references (PNRs), a time-based refund policy and per-flight occupancy and revenue reports.

> **Note:** I first built this project as a university course project. The original files were lost, so it was rebuilt in December 2026 with AI coding assistance (Claude). Every result shown comes from actually running the code.


## Features

- Search flights by route (e.g. KHI to ISB), sorted by departure time
- Register passengers by CNIC (13 digits); a returning passenger is found instead of duplicated
- Book a specific seat, with checks that:
  - the seat exists on that aircraft
  - it isn't already taken
  - the passenger doesn't already hold a seat on that flight
  - booking closes 1 hour before departure
- Unique 6-character PNR booking references
- Text seat map showing taken and free seats, with an aisle
- Cancellation with a refund policy: 90% back if cancelled 48+ hours before departure, 50% if 24 to 48 hours, nothing under 24 hours
- Cancelled seats become free to rebook
- Flight report: seats sold, load factor and revenue, including cancellation fees kept

## Design

- **Domain:** `Flight`, `Passenger` and `Booking` as Java records, plus a `Status` enum
- **Storage layer:** an `AirlineStore` interface with two implementations
  - `MySqlStore` uses JDBC with prepared statements and an upsert for booking status changes
  - `MemoryStore` keeps data in memory for the demo and for testing
- **Service layer:** `AirlineService` holds every business rule, independent of the database
- **Database:** `schema.sql` defines flights, passengers and bookings with keys, foreign keys and CHECK constraints

## Run it

Demo (no database needed):

```bash
javac -d out src/airline/AirlineApp.java
java -cp out airline.AirlineApp --demo
```

Interactive menu: `java -cp out airline.AirlineApp`

With MySQL:

```bash
mysql -u root -p < schema.sql
java -cp out:mysql-connector-j.jar airline.AirlineApp --mysql jdbc:mysql://localhost/airline_db root yourpassword
```

See `demo_output.txt` for a full run, including rejected bookings, refunds and the final report.

**Tools:** Java 17, JDBC, MySQL
