<div align="center">

# CineVerse | Backend

**A movie ticket booking platform with database-backed seat reservations, verified payments and event-driven notifications.**

[Live application](https://cineverse-booking.vercel.app) · [Backend](https://github.com/Vivek-Varma1/movie-booking-service-rabbitmq) · [Frontend](https://github.com/Vivek-Varma1/Movie-Booking-Frontend-PROD) · [Backend service](https://movie-booking-service-rabbitmq.onrender.com) · [Email service](https://movie-booking-email-service-rabbitmq.onrender.com)

![Java](https://img.shields.io/badge/Java-21-ED8B00) ![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1.0-6DB33F) ![PostgreSQL](https://img.shields.io/badge/PostgreSQL-4169E1) ![Redis](https://img.shields.io/badge/Redis-DC382D) ![RabbitMQ](https://img.shields.io/badge/RabbitMQ-FF6600) ![Maven](https://img.shields.io/badge/Build-Maven-C71A36)

</div>

## Contents

- [Overview and features](#overview-and-features)
- [Technology stack](#technology-stack)
- [Architecture](#architecture)
- [Authentication and security](#authentication-and-security)
- [Concurrent seat reservation](#concurrent-seat-reservation)
- [Booking lifecycle](#booking-lifecycle)
- [Razorpay payments](#razorpay-payments)
- [RabbitMQ and email](#rabbitmq-and-email)
- [QR tickets and check-in](#qr-tickets-and-check-in)
- [Database design](#database-design)
- [REST API reference](#rest-api-reference)
- [Project structure](#project-structure)
- [Local development](#local-development)
- [Deployment](#deployment)
- [Testing and performance](#testing-and-performance)
- [Engineering decisions](#engineering-decisions)
- [Limitations and future improvements](#limitations-and-future-improvements)
- [Related repository](#related-repository)
- [Contributing](#contributing)
- [Author](#author)

## Overview and features

CineVerse provides the server-side business logic for discovering movies, scheduling cinema shows, reserving seats, taking payments and issuing tickets. The core Spring Boot application is a **modular monolith**, organized around business features, with a separate email notification service. PostgreSQL is the source of truth for booking and inventory data; Redis stores short-lived authentication codes; RabbitMQ transports booking-confirmation events.

| Capability | Implementation |
|---|---|
| Authentication | Passwordless email OTP, JWT, cookie-based authentication and role-based authorization |
| Catalog | City-based movie discovery, search, show dates, posters and administrative movie management |
| Cinema inventory | Cities, theatres, screens, physical seats and show-specific seat layouts |
| Reservations | Ten-minute database-backed seat holds, row locks, entity versions and uniqueness constraints |
| Payments | Razorpay order creation and server-side signature/order validation |
| Tickets | PNG QR generation, booking-owner retrieval, public verification, staff/admin check-in |
| Notifications | HTTP OTP delivery request and RabbitMQ booking-confirmation event |
| Administration | Catalog and inventory management, booking search, revenue and booking statistics |

## Technology stack

| Layer | Technology / declared version |
|---|---|
| Runtime | Java 21, Spring Boot 4.1.0 (POM parent) |
| Web and security | Spring MVC, Spring Security, Jakarta Validation, JJWT 0.12.7 |
| Persistence | Spring Data JPA, Hibernate, PostgreSQL JDBC, HikariCP |
| Temporary data | Spring Data Redis, `StringRedisTemplate` |
| Messaging | Spring AMQP, RabbitMQ, Jackson JSON with JavaTimeModule |
| Mapping | MapStruct 1.6.3, Lombok, lombok-mapstruct-binding 0.2.0 |
| External integrations | Razorpay Java SDK 1.4.7, Cloudinary HTTP44 1.38.0, ZXing core/javase 3.5.4 |
| Build | Maven Wrapper, Spring Boot Maven plugin, Maven compiler annotation processors |
| Testing dependencies | Spring Boot starter-test and actuator, JPA, validation, MVC and security test starters |
| Infrastructure | Eclipse Temurin 21 JDK/JRE Docker images; Render service URLs |

![Spring Security](https://img.shields.io/badge/Spring%20Security-6DB33F)
![MapStruct](https://img.shields.io/badge/MapStruct-1.6.3-E34F26)
![Razorpay](https://img.shields.io/badge/Razorpay-1.4.7-3395FF)
![ZXing](https://img.shields.io/badge/ZXing-3.5.4-4285F4)
![Docker](https://img.shields.io/badge/Docker-2496ED)

Versions are declarations in `pom.xml`, not a verified resolved dependency tree. Spring Cloud dependency management declares 2025.1.0; Kafka dependencies are commented out.

## Architecture

```mermaid
flowchart LR
    UI[Frontend] -->|HTTPS REST| API
    subgraph Core[Spring Boot modular monolith]
        API[Controllers and security filters] --> S[Feature services and domain entities]
        S --> R[JPA repositories]
        S --> OTP[OTP storage]
        S --> P[Payment controller integration]
        S --> E[Booking event producer]
        S --> H[OTP HTTP client]
    end
    R --> DB[(PostgreSQL)]
    OTP --> RED[(Redis)]
    P --> PAY[Razorpay]
    E --> MQ[RabbitMQ topic exchange]
    MQ -.-> MAIL[Separate email service]
    H -->|HTTP POST| MAIL
```

The dashed arrow denotes the intended downstream notification integration; the consumer implementation is outside this repository. No separate deployment is implied for individual core packages.

| Package | Responsibility |
|---|---|
| `user`, `security` | Login, profile, JWT, cookie handling, authorization |
| `event` | Movie catalog, search and movie/show discovery, Cloudinary integration |
| `theatre` | Cities, theatres, screens and physical seats |
| `show` | Show scheduling, inventory and temporary seat holds |
| `booking` | Booking lifecycle, seat associations, history, admin analytics and event production |
| `ticket` | Ticket generation, QR retrieval, verification and check-in |
| `pricing` | Pricing strategy/rule classes; current show creation uses seat-category base prices |
| `config`, `common` | Payment controller, integrations, shared responses and exception handling |
| `testing` | Seat-reset utilities, not automated load tests |

Controllers expose HTTP contracts, services coordinate domain operations and transactions, and repositories manage relational access. MapStruct maps persistence entities into response DTOs. The entry point is `MovieBookingSystemApplication`, with scheduling enabled and the JVM default time zone set to Asia/Kolkata.

## Authentication and security

The active authentication service uses `OtpRedisStorageService`, not the separate in-memory `OtpStorageService`.

- Generates six digits using `SecureRandom`, including leading zeroes.
- Stores the code as a plaintext Redis value under `OTP:<email>` with a **two-minute TTL**.
- Requests email delivery synchronously through the configured email service's `/api/email/otp` endpoint.
- Compares the submitted code with the stored value and deletes the key on success. The read/compare/delete sequence is not atomic.
- Creates a user with default role `USER` if the email is new; otherwise loads the existing user.
- Returns an `AuthResponse` containing the JWT and user DTO, and sets the `access_token` cookie.

The JWT uses an HMAC signing key decoded from Base64, email as subject, issuance time and expiry. `jwt.expiration` is `2629800000` milliseconds (approximately 30.44 days). The cookie is HttpOnly, Secure, SameSite=None, path `/`, with max-age derived from JWT expiry. Logout clears the cookie; it does not revoke an already issued JWT.

`JwtAuthenticationFilter` reads the cookie, validates the signed token, loads user details and populates the security context. The filter runs before `UsernamePasswordAuthenticationFilter`; sessions are stateless. Method authorization is enabled. CORS allows credentials from localhost ports 3000/5173 and the deployed frontend. CSRF protection is disabled. The passwordless user entity returns null from `getPassword()`.

```mermaid
sequenceDiagram
    participant C as Client
    participant A as AuthenticationService
    participant R as Redis
    participant E as Email service
    participant D as PostgreSQL
    C->>A: POST /api/auth/send-otp
    A->>R: Store six-digit code with 2-minute TTL
    A->>E: POST /api/email/otp
    E-->>A: HTTP response
    A-->>C: MessageResponse
    C->>A: POST /api/auth/verify-otp
    A->>R: Read code
    alt Matching code
        A->>R: Delete OTP
        A->>D: Find or create user
        A-->>C: JWT, user and access_token cookie
    else Invalid or expired code
        A-->>C: Authentication error
    end
```

**Security boundaries:** OTP hashing, attempt counters and resend cooldowns are not implemented in the active Redis service. A five-minute TTL exists only in the unused in-memory implementation. Cookie authentication and disabled CSRF warrant review; do not treat CORS as a substitute for CSRF protection.

## Concurrent seat reservation

A physical `Seat` belongs to a screen; each scheduled `Show` has its own `ShowSeat` inventory with price and reservation state. This prevents a seat in one show from being confused with the same physical seat in another show.

`ShowSeatServiceImpl.lockSeats` runs inside a transaction and calls `findAllByShowIdAndIdInWithLock`, annotated with `PESSIMISTIC_WRITE`. It verifies that all requested IDs belong to the show, releases the requesting user's previously held seats omitted from the new selection, rejects booked seats and active holds belonging to another user, then sets owner and expiry to ten minutes from now. Expired holds can be overwritten. The response includes locked IDs and expiry (`Instant`).

```mermaid
flowchart TD
    A[Authenticated reservation request] --> B[Load requested ShowSeat rows with PESSIMISTIC_WRITE]
    B --> C{All IDs belong to show?}
    C -->|No| X[Reject request]
    C -->|Yes| D[Release omitted holds for same user]
    D --> E{Booked or active hold by another user?}
    E -->|Yes| X
    E -->|No| F[Set LOCKED, owner and expiry]
    F --> G[Commit transaction and return locked IDs]
    G --> H[Create booking while holds are valid]
```

Additional protection comes from `@Version` on `ShowSeat`, `Show` and `Booking`, a unique `(show_id, seat_id)` constraint and a unique `(show_seat_id, active_flag)` booking-seat constraint. Cancellation/expiration domain methods deactivate associations by assigning null to `active_flag`; PostgreSQL's ordinary unique constraint allows multiple nulls but only one true association for a given show seat. Optimistic lock and integrity conflicts map to HTTP 409.

This is **database locking, not Redis distributed locking**. Expiry is evaluated against the current time; the stored status is not necessarily rewritten when time passes. The active service does not demonstrate automatic cleanup of abandoned bookings. A stale active booking-seat association can therefore obstruct rebooking even when the seat hold has expired. The layout mapper returns stored status rather than dynamically converting expired holds to AVAILABLE. These distinctions matter under contention.

## Booking lifecycle

`BookingStatus` declares `CREATED`, `PAYMENT_STARTED`, `CONFIRMED`, `FAILED`, `CANCELLED` and `EXPIRED`.

```mermaid
stateDiagram-v2
    [*] --> CREATED
    CREATED --> PAYMENT_STARTED: startPayment
    PAYMENT_STARTED --> CONFIRMED: confirm
    CREATED --> CANCELLED: cancel
    PAYMENT_STARTED --> CANCELLED: cancel
    CREATED --> EXPIRED: expire
    PAYMENT_STARTED --> EXPIRED: expire
    note right of EXPIRED
        Domain transition exists;
        automatic invocation not established.
    end note
```

Creation validates active seat holds and ownership, sums prices from the database, adds booking-seat associations and immediately calls `startPayment()` before saving. Confirmation requires the booking owner, PAYMENT_STARTED status and valid holds; it marks seats BOOKED, confirms the booking, creates a ticket and publishes an event. Cancellation rejects confirmed bookings and releases held seats before calling the domain cancellation method. FAILED is declared but no active transition was established. EXPIRED is implemented as a domain method, not evidence of a scheduler. The booking GET and cancellation paths currently do not enforce booking ownership at service/controller level.

## Razorpay payments

```mermaid
sequenceDiagram
    participant C as Client
    participant B as Backend
    participant D as PostgreSQL
    participant R as Razorpay
    C->>B: Create booking
    B->>D: Validate holds and save PAYMENT_STARTED booking
    B-->>C: BookingResponse
    C->>B: POST /api/payments/create-order
    B->>D: Verify owner and booking state
    B->>R: Create INR order with bookingId note
    R-->>B: Order
    B-->>C: orderId, amount, currency, keyId, bookingId
    C->>R: Checkout
    R-->>C: Payment callback data
    C->>B: POST /api/payments/verify-payment
    B->>B: Verify payment signature
    B->>R: Fetch order
    B->>B: Compare booking note and amount
    B->>D: Confirm booking and create ticket
    B-->>C: SUCCESS and booking
```

The backend calculates the order amount from the stored `BigDecimal` total, multiplies by 100 and converts to integer paise. The receipt is `txn_booking_<bookingId>` and the order notes contain `bookingId`. Verification uses Razorpay `Utils.verifyPaymentSignature`, fetches the order and compares its note and amount to the booking (using exact long conversion for the expected amount). Confirmation independently checks ownership, state and seat holds.

A browser callback is not proof of payment by itself. The backend verifies its signature and order data. No persisted gateway order/payment association, payment capture/status fetch, webhook reconciliation, refund workflow or idempotent confirmation is established by the inspected payment controller. Invalid signature or mismatched order returns 400; order creation can return 500 for gateway/other exceptions. A payment arriving after hold expiry requires reconciliation; the current confirmation can reject it.

## RabbitMQ and email

`RabbitMQConfig` declares a topic exchange `booking.exchange`, routing key `booking.confirmed`, and a JSON converter configured with JavaTimeModule. `BookingEventProducer` calls `RabbitTemplate.convertAndSend` during booking confirmation. Despite its `booking.kafka` package name, this implementation uses RabbitMQ, not Kafka.

`BookingConfirmedEvent` contains `bookingId`, `ticketId`, `userId`, `email`, `userName`, `ticketNumber`, `movie`, `theatre`, `screen`, `showTime`, `seats` and `qrUrl`.

```mermaid
sequenceDiagram
    participant B as BookingService
    participant T as TicketService
    participant P as BookingEventProducer
    participant M as RabbitMQ
    participant E as External email service
    B->>T: Generate ticket
    T-->>B: Ticket with QR
    B->>P: BookingConfirmedEvent
    P->>M: booking.exchange / booking.confirmed
    M-->>E: Intended delivery through downstream binding
    Note over M,E: Queue and consumer are outside inspected core code
```

OTP delivery is separate: `OtpEmailClientService` delegates to `EmailNotificationClient`, which posts an email/code payload through a Spring `RestClient` configured by `EMAIL_SERVICE`. It is not published through RabbitMQ in this repository.

The booking event is published within the transactional service method, not by a verified after-commit outbox. Queue names, bindings, acknowledgments, retries, dead-letter handling, consumer code and Resend provider integration cannot be verified from the core repository. Publishing an event does not guarantee delivery or successful email processing.

RabbitMQ is a reasonable fit for routing discrete notification jobs to consumers; Kafka is typically considered when durable replayable event streams and independent consumer groups are central requirements. This is an architectural trade-off, not a benchmark result.

## QR tickets and check-in

`TicketServiceImpl` creates a ticket for a confirmed booking and uses ZXing `QRCodeWriter` to produce a 300 × 300 PNG stored in the ticket entity. QR content is the configured frontend URL plus `/ticket/verify/<ticketNumber>`. The booking event includes a backend QR URL; the producer currently constructs that URL using the deployed backend host.

Ticket retrieval by booking checks the authenticated user's ownership. QR image retrieval and verification by ticket number are public. Verification reports `USED`, `INVALID`, `EXPIRED` or `VALID` based on usage, confirmation and show end time.

Staff/admin check-in checks validity and a configured time window before the show. `application.yaml` defaults `CHECK_IN_OPENS_MINUTES_BEFORE` to **30**, while the service annotation fallback is 120; the YAML value governs normal configuration. A conditional repository update sets `usedAt` only when it is null, so concurrent scans cannot both mark the ticket used. This establishes a backend check-in capability, not proof of physical scanner integration or a complete cinema entry system.

## Database design

```mermaid
erDiagram
    CITY ||--o{ THEATRE : contains
    THEATRE ||--o{ SCREEN : contains
    SCREEN ||--o{ SEAT : defines
    SCREEN ||--o{ SHOW : hosts
    MOVIE ||--o{ SHOW : schedules
    MOVIE ||--o{ MOVIE_GENRE : classifies
    SHOW ||--o{ SHOW_SEAT : has
    SEAT ||--o{ SHOW_SEAT : instantiated_as
    USER o|--o{ SHOW_SEAT : holds
    USER ||--o{ BOOKING : makes
    SHOW ||--o{ BOOKING : receives
    BOOKING ||--o{ BOOKING_SEAT : contains
    SHOW_SEAT ||--o{ BOOKING_SEAT : referenced_by
    BOOKING ||--o| TICKET : issues
    CITY {
        long city_id PK
    }
    THEATRE {
        long theatre_id PK
        long city_id FK
    }
    SCREEN {
        long screen_id PK
        long theatre_id FK
    }
    SEAT {
        long seat_id PK
        long screen_id FK
    }
    MOVIE {
        long movie_id PK
    }
    MOVIE_GENRE {
        long movie_id FK
        string genre
    }
    SHOW {
        long show_id PK
        long movie_id FK
        long screen_id FK
        long version
    }
    SHOW_SEAT {
        long show_seat_id PK
        long show_id FK
        long seat_id FK
        long locked_by_user_id FK
        long version
    }
    USER {
        long id PK
    }
    BOOKING {
        long booking_id PK
        long show_id FK
        long user_id FK
        long version
    }
    BOOKING_SEAT {
        long booking_seat_id PK
        long booking_id FK
        long show_seat_id FK
        boolean active_flag
    }
    TICKET {
        long ticket_id PK
        long booking_id FK
    }
```

| Entity / table | Key constraints and important indexes |
|---|---|
| City / `cities` | Unique name |
| Theatre / `theatres` | City FK; index on city |
| Screen / `screens` | Unique theatre/name; theatre index |
| Seat / `seats` | Unique screen/row/number; screen index |
| Movie / `movies` | Unique movie name/language; name/language and status/release date indexes; genres in `movie_genres` element collection |
| Show / `shows` | Unique screen/date/slot; movie, screen, date indexes; version |
| ShowSeat / `show_seats` | Unique show/seat; show, status, show/ID, status/locked-until and lock-owner indexes; version |
| User / `users` | Unique email and phone number; role and enabled flag |
| Booking / `bookings` | User, status and show indexes; version; decimal total |
| BookingSeat / `booking_seats` | Unique show-seat/active-flag pair; booking and show-seat indexes |
| Ticket / `tickets` | Unique ticket number and booking FK; QR binary and used timestamp |

Primary keys use identity generation. Enum-backed properties include `Language`, `Genre`, `Certificate`, `MovieStatus`, `SeatCategory`, `ShowSlot`, `ShowStatus`, `ShowSeatStatus`, `BookingStatus` and `Role`; relevant entity mappings use string representation. Ticket verification status is a response string rather than a persisted ticket status enum. `ShowSeatStatus` distinguishes AVAILABLE, LOCKED and BOOKED. Roles include USER, ADMIN and STAFF as used in the security model.

Hibernate `ddl-auto: update` manages schema changes. No Flyway/Liquibase migration directory was found in the repository tree. PostgreSQL stores durable state; Redis holds OTPs with TTL; RabbitMQ handles message transport rather than authoritative inventory.

## REST API reference

The following routes are derived from controller annotations. `Public` means permitted by the filter chain; `Auth` means authenticated; `Admin` and `Staff/Admin` include method/route role restrictions. All paths are relative to the backend origin. Response DTOs are named exactly as declared; `[]` denotes a list. Unless noted, successful reads/updates return 200, create endpoints explicitly annotated as created return 201, and delete endpoints return 204 where shown.

### Authentication and users

| Method | Path | Access | Input | Response |
|---|---|---|---|---|
| POST | `/api/auth/send-otp` | Public | SendOtpRequest | MessageResponse |
| POST | `/api/auth/verify-otp` | Public | VerifyOtpRequest | AuthResponse + cookie |
| POST | `/api/auth/logout` | Public | — | MessageResponse + cleared cookie |
| GET | `/api/auth/me` | Public route, requires principal in service | — | UserResponse |
| PUT | `/api/users/profile` | Auth | UpdateProfileRequest | UserResponse |
| GET | `/api/users/{userId}` | Auth | userId | UserResponse |
| GET | `/api/users` | Admin | — | UserResponse[] |

### Movies

| Method | Path | Access | Input | Response |
|---|---|---|---|---|
| GET | `/api/movies` | Public | cityId query | MovieSummaryResponse[] |
| GET | `/api/movies/{movieId}` | Public | movieId | MovieResponse |
| GET | `/api/movies/search` | Public | query, cityId | MovieSummaryResponse[] |
| GET | `/api/movies/{movieId}/show-dates` | Public | movieId, cityId query | LocalDate[] |
| GET | `/api/movies/{movieId}/shows` | Public | movieId, cityId, showDate | MovieDateShowsResponse |
| GET | `/api/movies/admin` | Admin | — | MovieResponse[] |
| POST | `/api/movies` | Admin | Multipart request + poster | MovieResponse (201) |
| PATCH | `/api/movies/{movieId}` | Admin | Optional multipart request and poster | MovieResponse |
| DELETE | `/api/movies/{movieId}` | Admin | movieId | 204 |

### Cities, theatres and screens

| Method | Path | Access | Input | Response |
|---|---|---|---|---|
| GET | `/api/cities` | Public | — | CityResponse[] |
| POST | `/api/cities` | Admin | CreateCityRequest | CityResponse |
| POST | `/api/cities/bulk` | Admin | CreateCitiesRequest | CityResponse[] |
| PUT | `/api/cities/{cityId}` | Admin | CreateCityRequest | CityResponse |
| DELETE | `/api/cities/{cityId}` | Admin | cityId | 204 |
| GET | `/api/theatres` | Auth | — | TheatreSummaryResponse[] |
| GET | `/api/theatres/{theatreId}` | Auth | theatreId | TheatreResponse |
| POST | `/api/theatres` | Admin | CreateTheatreRequest | TheatreResponse (201) |
| PUT | `/api/theatres/{theatreId}` | Admin | UpdateTheatreRequest | TheatreResponse |
| DELETE | `/api/theatres/{theatreId}` | Admin | theatreId | 204 |
| GET | `/api/theatres/{theatreId}/screens` | Auth | theatreId | ScreenSummaryResponse[] |
| POST | `/api/theatres/{theatreId}/screens` | Admin | CreateScreenRequest | ScreenResponse (201) |
| DELETE | `/api/theatres/{theatreId}/screens/{screenId}` | Admin | theatreId, screenId | 204 |

### Shows and seats

| Method | Path | Access | Input | Response |
|---|---|---|---|---|
| GET | `/api/shows` | Public | — | ShowResponse[] |
| GET | `/api/shows/{showId}` | Public | showId | ShowResponse |
| POST | `/api/shows` | Admin | CreateShowRequest | ShowResponse (201) |
| DELETE | `/api/shows/{showId}` | Admin | showId | 204 |
| GET | `/api/shows/{showId}/seats` | Public | showId | ShowSeatLayoutResponse |
| GET | `/api/shows/{showId}/seat-ids` | Public | showId | Long[] |
| POST | `/api/shows/lock` | Auth | LockSeatsRequest | LockSeatsResponse |

### Bookings, payments and tickets

| Method | Path | Access | Input | Response |
|---|---|---|---|---|
| POST | `/api/bookings` | Auth | CreateBookingRequest | BookingResponse (201) |
| GET | `/api/bookings/me` | Auth | — | BookingResponse[] |
| GET | `/api/bookings/{bookingId}` | Auth | bookingId | BookingResponse |
| POST | `/api/bookings/{bookingId}/cancel` | Auth | bookingId | BookingResponse |
| GET | `/api/bookings/{ticketId}/qr` | Auth | ticketId | image/png |
| POST | `/api/payments/create-order` | Auth | bookingId | orderId, currency, amount, keyId, bookingId |
| POST | `/api/payments/verify-payment` | Auth | bookingId, razorpay_order_id, razorpay_payment_id, razorpay_signature | status, message, booking |
| GET | `/api/tickets/booking/{bookingId}` | Auth + owner | bookingId | TicketResponse |
| GET | `/api/tickets/{ticketId}/qr` | Public | ticketId | image/png |
| GET | `/api/tickets/verify/{ticketNumber}` | Public | ticketNumber | TicketVerifyResponse |

### Administration and operational routes

| Method | Path | Access | Input | Response |
|---|---|---|---|---|
| GET | `/api/admin/bookings` | Admin | Optional status, q, from, to; page=0, size=20 | PageResponse of AdminBookingResponse |
| GET | `/api/admin/stats` | Admin | days=30 | AdminStatsResponse |
| POST | `/api/admin/tickets/{ticketNumber}/check-in` | Staff/Admin | ticketNumber | TicketVerifyResponse |
| GET | `/ping` | Public | — | PONG |
| GET | `/test` | Auth | — | OK |
| POST | `/api/testing/reset` | Auth | — | All seats reset. |
| POST | `/api/testing/reset/{seatId}` | Auth | seatId | Seat reset. |

The testing reset routes mutate inventory and should not be used against production data. Their current authentication boundary is not admin-only. Swagger paths are permitted by security configuration, but no OpenAPI dependency was established in the POM; do not assume generated Swagger documentation exists.

### Request DTO fields

| DTO | Fields |
|---|---|
| SendOtpRequest | email (valid email) |
| VerifyOtpRequest | email, otp (six-digit string) |
| UpdateProfileRequest | name (2–50 chars), phoneNumber (10–15 digits, optional leading +, nonzero first digit) |
| CreateMovieRequest | movieName, durationInMinutes (30–500), language, genres, certificate, movieStatus, releaseDate, trailerUrl, synopsis |
| UpdateMovieRequest | movieStatus, posterUrl, trailerUrl, synopsis |
| CreateCityRequest | name |
| CreateCitiesRequest | cities (nonempty string list) |
| CreateTheatreRequest / UpdateTheatreRequest | name, address, cityId |
| CreateScreenRequest | name, lastRow, seatsPerRow, seatRules (list of SeatGenerationRuleRequest) |
| SeatGenerationRuleRequest | fromRow, toRow, seatCategory |
| CreateShowRequest | movieId, screenId, showDate (present or future), showSlot |
| LockSeatsRequest | showId, showSeatIds (list of show-seat IDs) |
| CreateBookingRequest | showId, showSeatIds (nonempty list) |

Dates are represented by Java `LocalDate` (ISO date format); enum fields must match declared enum constants. Movie multipart `request` is a JSON part; `poster` is a file part. Payment verification uses a string-valued map, so supply bookingId as a string in that request. The authenticated user comes from the principal rather than the booking request body.

### Response DTO fields

| DTO | Fields |
|---|---|
| MessageResponse | message |
| AuthResponse | token, user |
| UserResponse | id, name, email, phoneNumber, role |
| MovieResponse | id, movieName, durationInMinutes, language, genres, certificate, movieStatus, releaseDate, posterUrl, trailerUrl, synopsis |
| MovieSummaryResponse | id, movieName, language, durationInMinutes, certificate, releaseDate, posterUrl |
| MovieDateShowsResponse | movie, city, showDate, theatres |
| CitySummaryResponse | cityId, cityName |
| TheatreShowResponse | theatreId, theatreName, address, shows (ShowResponse[]) |
| CityResponse | cityId, name |
| TheatreResponse | id, name, address, cityId, cityName, screens |
| TheatreSummaryResponse | id, name, address, cityId, cityName |
| ScreenResponse | id, name, totalSeats, seats |
| ScreenSummaryResponse | id, name, totalSeats |
| SeatResponse | seatId, seatLabel, seatCategory |
| ShowResponse | showId, startTime, endTime, durationInMinutes, screenId, screenName, theatreId, theatreName, movieId, movieName, availableSeats, totalSeats, minimumPrice, status, showSlot |
| ShowSeatLayoutResponse | showId, movieName, showDate, showSlot, theatreName, screenName, rows |
| SeatRowResponse | row, seats (ShowSeatResponse[]) |
| ShowSeatResponse (show package) | showSeatId, seatId, seatNumber, seatLabel, seatCategory, price, status |
| LockSeatsResponse | lockedSeatIds, lockedUntil |
| BookingResponse | bookingId, userId, showId, movieName, theatreName, screenName, bookingStatus, totalAmount, bookedAt, seats, showStartTime, posterUrl |
| BookingSeatResponse | showSeatId, seatLabel, price |
| TicketResponse | ticketNumber, movie, theatre, screen, showTime, seats, issuedAt, qrCode |
| TicketVerifyResponse | ticketNumber, status, movieName, theatreName, screenName, showStartTime, seats, usedAt |
| PageResponse | items, page, size, totalItems, totalPages |
| AdminBookingResponse | bookingId, status, totalAmount, bookedAt, userId, userName, userEmail, userPhone, movieName, theatreName, screenName, showStartTime, seats, ticketNumber |
| AdminStatsResponse | days, revenue, revenueToday, confirmedBookings, ticketsSold, pendingPayments, daily, topMovies |
| DailyPoint | date, revenue, bookings |
| TopMovie | movieName, language, revenue, bookings |

The global exception handler uses HTTP 400 for validation/invalid seat selection and Razorpay exceptions; 404 for missing resources; 409 for invalid booking state, seat conflicts, expired holds, optimistic locking and data integrity failures; 403 for ownership/access-denied exceptions; and 500 for generic exceptions. Many errors use `APIResponse` (`message`, `status` boolean); validation and payment-controller errors have separate structures. Invalid OTP throws `BadCredentialsException`; do not assume a specific HTTP code without testing the security/exception-handler interaction.

## Project structure

Actual tracked package/directory names (feature subtrees abbreviated; spelling retained):

```text
movie-booking-service-rabbitmq/
├── .mvn/wrapper/
├── .gitattributes
├── .gitignore
├── Dockerfile
├── build.log
├── mvnw
├── mvnw.cmd
├── pom.xml
├── README.md                        # this documentation
└── src/
    ├── main/
    │   ├── java/com/vivekvarma1/moviebooking/
    │   │   ├── MovieBookingSystemApplication.java
    │   │   ├── booking/             # controller, dto, entity, event, kafka, mapper, repository, service
    │   │   ├── common/              # shared errors, responses, base entity
    │   │   ├── config/              # RabbitMQ, Cloudinary, payments, ping
    │   │   ├── event/               # movie catalog; respository, serivce
    │   │   ├── pricing/strategy/
    │   │   ├── security/            # cookie, jwt, security configuration
    │   │   ├── show/                # controller, dto, entity, mapper, repository, service
    │   │   ├── testing/             # controller, service
    │   │   ├── theatre/             # controller, dto, entity, mapper, repository, service
    │   │   ├── ticket/              # controller, entity, repository, response, service
    │   │   └── user/                # controller, entity, event, kafka, mapper, repository, request, response, service
    │   └── resources/application.yaml
    └── test/java/com/vivekvarma1/moviebooking/
        └── MovieBookingSystemApplicationTests.java
```

## Local development

Install JDK 21 and make PostgreSQL, Redis and RabbitMQ accessible. The Maven wrapper avoids requiring a separate Maven installation. Provision an empty development database and a database account with schema modification rights (the application uses Hibernate schema update). Arrange a compatible email service for OTP login, Cloudinary credentials for poster operations, and Razorpay test-mode credentials for payment testing.

```bash
git clone https://github.com/Vivek-Varma1/movie-booking-service-rabbitmq.git
cd movie-booking-service-rabbitmq
java -version
./mvnw -version
```

Example database creation using a local PostgreSQL administrator:

```sql
CREATE DATABASE movie_booking;
```

Use your development account and grant the necessary database/schema privileges separately. The YAML expects `DB_URL`; username/password properties are not explicitly declared, so a JDBC URL carrying credentials or standard Spring datasource environment overrides may be needed.

| Environment variable | Purpose / default |
|---|---|
| `DB_URL` | PostgreSQL JDBC URL |
| `REDIS_URL` | Redis connection URL |
| `RABBITMQ_URL` | AMQP connection address |
| `SECRET_KEY` | Base64-encoded HMAC signing key |
| `EMAIL_SERVICE` | Email service base URL |
| `CLOUD_NAME` | Cloudinary cloud name |
| `API_KEY` | Cloudinary API key |
| `API_SECRET` | Cloudinary API secret |
| `RAZORPAY_KEY_ID` | Razorpay key ID |
| `RAZORPAY_KEY_SECRET` | Razorpay key secret |
| `PORT` | 8080 |
| `FRONTEND_URL` | https://cineverse-booking.vercel.app |
| `CHECK_IN_OPENS_MINUTES_BEFORE` | 30 |

Example shell setup (replace placeholders; do not commit them):

```bash
export DB_URL='jdbc:postgresql://localhost:5432/movie_booking'
export SPRING_DATASOURCE_USERNAME='<development-user>'
export SPRING_DATASOURCE_PASSWORD='<development-password>'
export REDIS_URL='redis://localhost:6379'
export RABBITMQ_URL='amqp://<user>:<password>@localhost:5672'
export SECRET_KEY="$(openssl rand -base64 32)"
export EMAIL_SERVICE='http://localhost:8081'
export CLOUD_NAME='<cloud-name>'
export API_KEY='<cloudinary-key>'
export API_SECRET='<cloudinary-secret>'
export RAZORPAY_KEY_ID='<test-key-id>'
export RAZORPAY_KEY_SECRET='<test-key-secret>'
export FRONTEND_URL='http://localhost:5173'
export PORT=8080
export CHECK_IN_OPENS_MINUTES_BEFORE=30
./mvnw spring-boot:run
```

The email service port above is an illustrative local choice, not a discovered deployment setting. The Spring datasource username/password overrides are standard Spring properties, not explicit project placeholders. Use TLS-capable local browser testing for Secure cookies, or a client that can manage cookies; the current filter does not read a Bearer header. The frontend URL setting does not dynamically alter the hard-coded CORS origin list.

```bash
curl http://localhost:8080/ping
./mvnw test
./mvnw clean package
java -jar target/movie-booking-system-0.0.1-SNAPSHOT.jar
```

On Windows, use `mvnw.cmd` instead of `./mvnw`.

## Deployment

The tracked Dockerfile builds with `eclipse-temurin:21-jdk` using `./mvnw clean package -DskipTests`, copies the JAR into an `eclipse-temurin:21-jre` image, exposes port 8080 and runs `java -jar app.jar`.

```mermaid
flowchart LR
    V[Vercel frontend URL] --> B[Render backend URL]
    B --> PG[(PostgreSQL)]
    B --> RD[(Redis)]
    B --> MQ[RabbitMQ]
    B --> RP[Razorpay]
    B --> CL[Cloudinary]
    B -->|OTP HTTP request| E[Separate email service URL on Render]
    MQ -.-> E
```

The application configuration references Neon autosuspend in Hikari comments; the actual database URL is injected, so the live provider/account is not independently established. Upstash and the RabbitMQ hosting provider likewise cannot be confirmed from the environment-variable placeholders. The deployed service URLs are project-supplied, not a live health check or confirmation of deployment settings. No Render manifest was found in the tracked tree.

Hikari is configured with a maximum pool size of 10, minimum idle 0, connection timeout 15 seconds, idle timeout 120 seconds and maximum lifetime 30 minutes. JPA disables open-in-view and configures batch size/default batch fetch size of 50. Tomcat configuration declares max threads 200, minimum spare 20 and accept count 500. Database health indicator is disabled. These are configuration values, not measured capacity.

## Testing and performance

The tracked test tree contains `MovieBookingSystemApplicationTests.java`. Test dependencies are declared for Spring Boot, MVC, security, JPA, validation and actuator. No dedicated load-test scripts or Testcontainers setup were identified in the tree. The `testing` package provides reset operations and must not be mistaken for automated tests. The Docker build skips tests.

A recent show-listing implementation uses `ShowSummaryProjection` and `findUpcomingShowSummaries` to assemble summary DTOs instead of loading all show-seat entities in the list path. This reduces the need to hydrate full entity graphs; the impact must be measured rather than assumed.

**Proposed performance validation (not completed benchmarks):** run against an isolated environment at 100, 500 and 1,000 virtual users, measure p50/p95/p99 latency, error rates, heap/GC, database connection pressure and seat conflict rates. Validate that simultaneous requests for one seat cannot produce two active bookings, and test hold expiry, payment retries and simultaneous ticket check-in. No measured throughput, latency or coverage is claimed.

## Engineering decisions

| Decision | Reasoning / trade-off |
|---|---|
| Modular monolith | Keeps core business transactions local and simplifies deployment; scales as a whole |
| PostgreSQL inventory | Relational constraints and transactional row locks enforce consistency; hot seats can contend |
| Pessimistic + optimistic concurrency | Serialize requested seat holds and detect conflicting entity updates; lock ordering and retry behavior still matter |
| Redis OTP TTL | Short-lived data expires independently of the relational schema; atomic consumption and abuse controls need improvement |
| RabbitMQ booking notifications | Decouples email processing from the core's notification work; broker/database consistency needs explicit design |
| Razorpay | Delegates checkout to a payment provider while validating callback data server-side; reconciliation remains essential |
| MapStruct DTOs | Explicit API mapping and generated mapping code; mappings must evolve with entities |

## Limitations and future improvements

The following are engineering review observations, not claims of implemented protections:

- Add booking ownership enforcement to booking retrieval/cancellation and review authenticated user-by-ID exposure. Restrict inventory reset endpoints to isolated test environments and privileged access.
- Add OTP hashing, resend cooldowns, rate limiting, attempt limits and atomic single-use consumption. Review JWT lifetime, malformed-token handling and revocation strategy. Reassess CSRF with cookie-based authentication.
- Implement transactional expiry cleanup for abandoned bookings, release active booking-seat associations, and reconcile stale display status. Review cancellation behavior when an expired hold has been acquired by another user.
- Persist gateway order/payment identifiers, enforce idempotency, validate payment status/capture and currency, implement webhook reconciliation and refund handling for late payments.
- Publish booking events using an after-commit/outbox strategy where required; establish explicit consumer idempotency and retry/dead-letter policy. Avoid logging full event payloads containing customer information.
- Replace hard-coded QR service origins with configuration; assess public QR/verification exposure and privacy. Verify the downstream notification application's behavior separately.
- Adopt versioned schema migrations, stronger integration/concurrency tests, performance measurements and production observability.

## Related repository

The [CineVerse frontend repository](https://github.com/Vivek-Varma1/Movie-Booking-Frontend-PROD) provides the user interface and interacts with this backend through REST APIs. The [live application](https://cineverse-booking.vercel.app) is the entry point for users. The frontend and email service code are outside the scope of this backend document.

## Contributing

Use Java 21 and the Maven wrapper; configure isolated development services and test credentials. Keep business logic within feature services/domain entities, API validation in request DTOs, and persistence logic in repositories. Preserve authorization and inventory constraints when introducing new endpoints. Run `./mvnw test` and review the diff before submitting changes through the repository's normal contribution process. Never commit secrets or real customer/payment data.

## Author

Maintained under the GitHub account [Vivek-Varma1](https://github.com/Vivek-Varma1).

---

<sub>Source review baseline: [bf6b84c](https://github.com/Vivek-Varma1/movie-booking-service-rabbitmq/tree/bf6b84cdae5780a9233f2f71ba48ec251c0b2779). Documentation reflects inspected source and declared configuration, not an executed deployment or benchmark. The complete repository tree and principal controllers, entities, configuration, service paths and API DTOs were reviewed; not every auxiliary file was read in full.</sub>
