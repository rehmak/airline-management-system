package airline;

import java.sql.*;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Airline Management System
 * Flights, passengers and seat bookings, with a seat map, PNR booking
 * references, a time-based refund policy and occupancy reports.
 *
 * Storage is behind the AirlineStore interface:
 *   - MySqlStore  : real MySQL database through JDBC (see schema.sql)
 *   - MemoryStore : in-memory store, used for the demo and for tests
 *
 * Run:  java airline.AirlineApp --demo
 *       java -cp .:mysql-connector-j.jar airline.AirlineApp --mysql jdbc:mysql://localhost/airline_db user pass
 */
public class AirlineApp {

    enum Status { CONFIRMED, CANCELLED }
    record Flight(String code, String origin, String destination, LocalDateTime departure, int rows, int perRow, int farePkr) {
        int capacity() { return rows * perRow; }
    }
    record Passenger(int id, String name, String cnic) {}
    record Booking(String pnr, String flightCode, int passengerId, String seat, int farePaid, Status status, int refundPkr) {}

    // ---------- Storage ----------
    interface AirlineStore {
        List<Flight> flights();
        Passenger addPassenger(String name, String cnic);
        List<Passenger> passengers();
        void saveBooking(Booking b);           // insert or update by PNR
        List<Booking> bookings();
    }

    static class MemoryStore implements AirlineStore {
        private final List<Flight> flights = List.of(
            new Flight("PK301", "KHI", "ISB", LocalDateTime.of(2026, 12, 20, 8, 0), 6, 4, 18500),
            new Flight("PK302", "ISB", "KHI", LocalDateTime.of(2026, 12, 20, 19, 0), 6, 4, 18500),
            new Flight("PK210", "KHI", "LHE", LocalDateTime.of(2026, 12, 20, 11, 30), 6, 4, 16000));
        private final List<Passenger> passengers = new ArrayList<>();
        private final Map<String, Booking> bookings = new LinkedHashMap<>();
        public List<Flight> flights() { return flights; }
        public Passenger addPassenger(String name, String cnic) {
            Passenger p = new Passenger(passengers.size() + 1, name, cnic); passengers.add(p); return p;
        }
        public List<Passenger> passengers() { return passengers; }
        public void saveBooking(Booking b) { bookings.put(b.pnr(), b); }
        public List<Booking> bookings() { return new ArrayList<>(bookings.values()); }
    }

    static class MySqlStore implements AirlineStore {
        private final Connection con;
        MySqlStore(String url, String user, String pass) throws SQLException { con = DriverManager.getConnection(url, user, pass); }
        public List<Flight> flights() {
            List<Flight> out = new ArrayList<>();
            try (ResultSet r = con.createStatement().executeQuery("SELECT * FROM flights")) {
                while (r.next()) out.add(new Flight(r.getString("code"), r.getString("origin"), r.getString("destination"),
                    r.getTimestamp("departure").toLocalDateTime(), r.getInt("seat_rows"), r.getInt("seats_per_row"), r.getInt("fare_pkr")));
            } catch (SQLException e) { throw new RuntimeException(e); }
            return out;
        }
        public Passenger addPassenger(String name, String cnic) {
            try (PreparedStatement ps = con.prepareStatement("INSERT INTO passengers(name,cnic) VALUES(?,?)", Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, name); ps.setString(2, cnic); ps.executeUpdate();
                ResultSet k = ps.getGeneratedKeys(); k.next(); return new Passenger(k.getInt(1), name, cnic);
            } catch (SQLException e) { throw new RuntimeException(e); }
        }
        public List<Passenger> passengers() {
            List<Passenger> out = new ArrayList<>();
            try (ResultSet r = con.createStatement().executeQuery("SELECT id,name,cnic FROM passengers")) {
                while (r.next()) out.add(new Passenger(r.getInt(1), r.getString(2), r.getString(3)));
            } catch (SQLException e) { throw new RuntimeException(e); }
            return out;
        }
        public void saveBooking(Booking b) {
            String sql = "INSERT INTO bookings(pnr,flight_code,passenger_id,seat,fare_paid,status,refund_pkr) VALUES(?,?,?,?,?,?,?) "
                       + "ON DUPLICATE KEY UPDATE status=VALUES(status), refund_pkr=VALUES(refund_pkr)";
            try (PreparedStatement ps = con.prepareStatement(sql)) {
                ps.setString(1, b.pnr()); ps.setString(2, b.flightCode()); ps.setInt(3, b.passengerId());
                ps.setString(4, b.seat()); ps.setInt(5, b.farePaid()); ps.setString(6, b.status().name()); ps.setInt(7, b.refundPkr());
                ps.executeUpdate();
            } catch (SQLException e) { throw new RuntimeException(e); }
        }
        public List<Booking> bookings() {
            List<Booking> out = new ArrayList<>();
            try (ResultSet r = con.createStatement().executeQuery("SELECT pnr,flight_code,passenger_id,seat,fare_paid,status,refund_pkr FROM bookings")) {
                while (r.next()) out.add(new Booking(r.getString(1), r.getString(2), r.getInt(3), r.getString(4),
                    r.getInt(5), Status.valueOf(r.getString(6)), r.getInt(7)));
            } catch (SQLException e) { throw new RuntimeException(e); }
            return out;
        }
    }

    // ---------- Business rules ----------
    static class AirlineService {
        private final AirlineStore db;
        private final Random rnd = new Random(7);
        AirlineService(AirlineStore db) { this.db = db; }

        Flight flight(String code) {
            return db.flights().stream().filter(f -> f.code().equalsIgnoreCase(code)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No flight " + code));
        }

        List<Flight> search(String from, String to) {
            return db.flights().stream().filter(f -> f.origin().equals(from) && f.destination().equals(to))
                .sorted(Comparator.comparing(Flight::departure)).collect(Collectors.toList());
        }

        Passenger register(String name, String cnic) {
            if (!cnic.matches("\\d{13}")) throw new IllegalArgumentException("CNIC must be 13 digits without dashes");
            return db.passengers().stream().filter(p -> p.cnic().equals(cnic)).findFirst()
                .orElseGet(() -> db.addPassenger(name.trim(), cnic));
        }

        Set<String> takenSeats(String code) {
            return db.bookings().stream().filter(b -> b.flightCode().equals(code) && b.status() == Status.CONFIRMED)
                .map(Booking::seat).collect(Collectors.toSet());
        }

        boolean validSeat(Flight f, String seat) {
            if (!seat.matches("\\d{1,2}[A-J]")) return false;
            int row = Integer.parseInt(seat.substring(0, seat.length() - 1));
            int col = seat.charAt(seat.length() - 1) - 'A';
            return row >= 1 && row <= f.rows() && col < f.perRow();
        }

        Booking book(String code, int passengerId, String seat, LocalDateTime now) {
            Flight f = flight(code);
            if (!now.isBefore(f.departure().minusHours(1))) throw new IllegalStateException("Booking closes 1 hour before departure");
            if (!validSeat(f, seat)) throw new IllegalArgumentException("Seat " + seat + " does not exist on " + code);
            if (takenSeats(code).contains(seat)) throw new IllegalStateException("Seat " + seat + " on " + code + " is already taken");
            boolean already = db.bookings().stream().anyMatch(b -> b.flightCode().equals(code)
                && b.passengerId() == passengerId && b.status() == Status.CONFIRMED);
            if (already) throw new IllegalStateException("Passenger already has a seat on " + code);
            Booking b = new Booking(newPnr(), code, passengerId, seat, f.farePkr(), Status.CONFIRMED, 0);
            db.saveBooking(b);
            return b;
        }

        /** Refund policy: 90% if cancelled 48h+ before departure, 50% between 24h and 48h, none after that. */
        static int refundFor(int fare, Duration beforeDeparture) {
            long h = beforeDeparture.toHours();
            if (h >= 48) return fare * 90 / 100;
            if (h >= 24) return fare / 2;
            return 0;
        }

        Booking cancel(String pnr, LocalDateTime now) {
            Booking b = db.bookings().stream().filter(x -> x.pnr().equals(pnr)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("No booking " + pnr));
            if (b.status() == Status.CANCELLED) throw new IllegalStateException("Booking " + pnr + " is already cancelled");
            Flight f = flight(b.flightCode());
            int refund = refundFor(b.farePaid(), Duration.between(now, f.departure()));
            Booking c = new Booking(b.pnr(), b.flightCode(), b.passengerId(), b.seat(), b.farePaid(), Status.CANCELLED, refund);
            db.saveBooking(c);
            return c;
        }

        String seatMap(String code) {
            Flight f = flight(code);
            Set<String> taken = takenSeats(code);
            StringBuilder sb = new StringBuilder("      ");
            for (int c = 0; c < f.perRow(); c++) sb.append((char) ('A' + c)).append(c == f.perRow() / 2 - 1 ? "   " : " ");
            sb.append("\n");
            for (int r = 1; r <= f.rows(); r++) {
                sb.append(String.format("  %2d  ", r));
                for (int c = 0; c < f.perRow(); c++) {
                    sb.append(taken.contains(r + "" + (char) ('A' + c)) ? "X" : ".").append(c == f.perRow() / 2 - 1 ? "   " : " ");
                }
                sb.append("\n");
            }
            return sb.append("  (X = taken, . = free)").toString();
        }

        void report() {
            System.out.printf("  %-6s %-9s %-17s %8s %9s %14s%n", "Flight", "Route", "Departure", "Sold", "Load", "Revenue (PKR)");
            for (Flight f : db.flights()) {
                List<Booking> bs = db.bookings().stream().filter(b -> b.flightCode().equals(f.code())).toList();
                long sold = bs.stream().filter(b -> b.status() == Status.CONFIRMED).count();
                int revenue = bs.stream().mapToInt(b -> b.status() == Status.CONFIRMED ? b.farePaid() : b.farePaid() - b.refundPkr()).sum();
                System.out.printf("  %-6s %-9s %-17s %4d/%-3d %8.0f%% %,14d%n", f.code(), f.origin() + "-" + f.destination(),
                    fmt(f.departure()), sold, f.capacity(), 100.0 * sold / f.capacity(), revenue);
            }
        }

        private String newPnr() {
            String chars = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
            Set<String> used = db.bookings().stream().map(Booking::pnr).collect(Collectors.toSet());
            String p;
            do { StringBuilder sb = new StringBuilder(); for (int i = 0; i < 6; i++) sb.append(chars.charAt(rnd.nextInt(chars.length()))); p = sb.toString(); }
            while (used.contains(p));
            return p;
        }
    }

    static final DateTimeFormatter F = DateTimeFormatter.ofPattern("dd MMM HH:mm");
    static String fmt(LocalDateTime t) { return t.format(F); }

    static void tryIt(String label, Runnable r) {
        try { r.run(); System.out.println("  " + label + " -> allowed (unexpected)"); }
        catch (RuntimeException e) { System.out.println("  " + label + " -> rejected: " + e.getMessage()); }
    }

    // ---------- Demo ----------
    static void demo(AirlineService s) {
        System.out.println("=== Airline Management System: demo run ===\n");
        LocalDateTime now = LocalDateTime.of(2026, 12, 15, 12, 0);   // fixed "today" so the run is repeatable
        System.out.println("Today is " + fmt(now) + ". Searching KHI -> ISB:");
        s.search("KHI", "ISB").forEach(f -> System.out.printf("  %s  departs %s  fare PKR %,d  (%d seats)%n",
            f.code(), fmt(f.departure()), f.farePkr(), f.capacity()));

        System.out.println("\nRegistering passengers...");
        Passenger a = s.register("Usman Tariq", "4210112345671");
        Passenger b = s.register("Mariam Shah", "4210198765432");
        Passenger c = s.register("Imran Qureshi", "3520212345678");
        Passenger d = s.register("Hira Javed", "4220156789012");
        System.out.println("  " + a + "\n  " + b + "\n  " + c + "\n  " + d);
        tryIt("Register CNIC with dashes", () -> s.register("Test", "42101-1234567-1"));

        System.out.println("\nBooking seats on PK301...");
        Booking b1 = s.book("PK301", a.id(), "1A", now);
        Booking b2 = s.book("PK301", b.id(), "1B", now);
        Booking b3 = s.book("PK301", c.id(), "3C", now);
        Booking b4 = s.book("PK210", d.id(), "2D", now);
        for (Booking x : List.of(b1, b2, b3, b4))
            System.out.printf("  PNR %s  %s seat %-3s passenger %d  PKR %,d%n", x.pnr(), x.flightCode(), x.seat(), x.passengerId(), x.farePaid());
        tryIt("Book taken seat 1A", () -> s.book("PK301", d.id(), "1A", now));
        tryIt("Book seat 9Z", () -> s.book("PK301", d.id(), "9Z", now));
        tryIt("Book Usman a second seat on PK301", () -> s.book("PK301", a.id(), "4A", now));
        tryIt("Book 30 minutes before departure", () -> s.book("PK302", d.id(), "1A", LocalDateTime.of(2026, 12, 20, 18, 30)));

        System.out.println("\nSeat map for PK301:");
        System.out.println(s.seatMap("PK301"));

        System.out.println("\nCancellations and refunds (90% if 48h+ before, 50% if 24-48h, 0 if under 24h):");
        Booking x1 = s.cancel(b2.pnr(), now);                                   // 5 days before
        Booking x2 = s.cancel(b4.pnr(), LocalDateTime.of(2026, 12, 19, 9, 0));  // ~26.5h before
        System.out.printf("  %s cancelled 5 days early     -> refund PKR %,d of %,d%n", x1.pnr(), x1.refundPkr(), x1.farePaid());
        System.out.printf("  %s cancelled ~26 hours early  -> refund PKR %,d of %,d%n", x2.pnr(), x2.refundPkr(), x2.farePaid());
        tryIt("Cancel " + b2.pnr() + " again", () -> s.cancel(b2.pnr(), now));
        Booking b5 = s.book("PK301", d.id(), "1B", now);
        System.out.printf("  Freed seat 1B rebooked: PNR %s for passenger %d%n", b5.pnr(), b5.passengerId());

        System.out.println("\nFlight report (revenue counts kept cancellation fees):");
        s.report();
    }

    public static void main(String[] args) throws Exception {
        AirlineStore db = (args.length >= 4 && args[0].equals("--mysql")) ? new MySqlStore(args[1], args[2], args[3]) : new MemoryStore();
        AirlineService s = new AirlineService(db);
        if (args.length > 0 && args[0].equals("--demo")) { demo(s); return; }
        Scanner in = new Scanner(System.in);
        while (true) {
            System.out.println("\n1) Search  2) Register passenger  3) Book seat  4) Cancel  5) Seat map  6) Report  0) Exit");
            System.out.print("> ");
            String ch = in.nextLine().trim();
            try {
                switch (ch) {
                    case "1" -> { System.out.print("From (e.g. KHI): "); String f = in.nextLine().trim().toUpperCase();
                        System.out.print("To: "); String t = in.nextLine().trim().toUpperCase();
                        s.search(f, t).forEach(x -> System.out.println("  " + x)); }
                    case "2" -> { System.out.print("Name: "); String n = in.nextLine();
                        System.out.print("CNIC (13 digits): "); System.out.println("  " + s.register(n, in.nextLine().trim())); }
                    case "3" -> { System.out.print("Flight: "); String f = in.nextLine().trim().toUpperCase();
                        System.out.println(s.seatMap(f));
                        System.out.print("Passenger id: "); int p = Integer.parseInt(in.nextLine().trim());
                        System.out.print("Seat: "); System.out.println("  " + s.book(f, p, in.nextLine().trim().toUpperCase(), LocalDateTime.now())); }
                    case "4" -> { System.out.print("PNR: "); System.out.println("  " + s.cancel(in.nextLine().trim().toUpperCase(), LocalDateTime.now())); }
                    case "5" -> { System.out.print("Flight: "); System.out.println(s.seatMap(in.nextLine().trim().toUpperCase())); }
                    case "6" -> s.report();
                    case "0" -> { return; }
                    default -> System.out.println("Unknown option");
                }
            } catch (RuntimeException e) { System.out.println("Error: " + e.getMessage()); }
        }
    }
}
