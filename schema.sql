-- Airline Management System: MySQL schema
CREATE DATABASE IF NOT EXISTS airline_db;
USE airline_db;

CREATE TABLE flights (
    code        VARCHAR(10) PRIMARY KEY,          -- e.g. PK301
    origin      CHAR(3)     NOT NULL,             -- IATA code, e.g. KHI
    destination CHAR(3)     NOT NULL,
    departure   DATETIME    NOT NULL,
    seat_rows   INT         NOT NULL CHECK (seat_rows > 0),
    seats_per_row INT       NOT NULL CHECK (seats_per_row BETWEEN 1 AND 10),
    fare_pkr    INT         NOT NULL CHECK (fare_pkr > 0),
    CHECK (origin <> destination)
);

CREATE TABLE passengers (
    id          INT AUTO_INCREMENT PRIMARY KEY,
    name        VARCHAR(100) NOT NULL,
    cnic        CHAR(13)     NOT NULL UNIQUE
);

CREATE TABLE bookings (
    pnr          CHAR(6)     PRIMARY KEY,         -- booking reference
    flight_code  VARCHAR(10) NOT NULL,
    passenger_id INT         NOT NULL,
    seat         VARCHAR(4)  NOT NULL,            -- e.g. 3C
    fare_paid    INT         NOT NULL,
    status       ENUM('CONFIRMED','CANCELLED') NOT NULL DEFAULT 'CONFIRMED',
    refund_pkr   INT         NOT NULL DEFAULT 0,
    FOREIGN KEY (flight_code)  REFERENCES flights(code),
    FOREIGN KEY (passenger_id) REFERENCES passengers(id),
    INDEX idx_flight_seat (flight_code, seat)
    -- a seat can only hold one CONFIRMED booking; enforced in AirlineService.book()
);

-- Sample flights
INSERT INTO flights VALUES
 ('PK301', 'KHI', 'ISB', '2026-12-20 08:00:00', 6, 4, 18500),
 ('PK302', 'ISB', 'KHI', '2026-12-20 19:00:00', 6, 4, 18500),
 ('PK210', 'KHI', 'LHE', '2026-12-20 11:30:00', 6, 4, 16000);
