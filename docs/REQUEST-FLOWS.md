# How every call travels through ShopStream

Every endpoint, end to end, with the real class and method names. Start with diagram 1 for the whole trip, then use the later ones to zoom in.

- [1. The whole trip: placing an order](#1-the-whole-trip-placing-an-order)
- [2. What happens to every request first](#2-what-happens-to-every-request-first)
- [3. How an order ends](#3-how-an-order-ends)
- [4. Placing an order, in time order](#4-placing-an-order-in-time-order)
- [5. Reading an order](#5-reading-an-order)
- [6. Settling a pending order](#6-settling-a-pending-order)
- [7. Inside a payment call: breaker and retry](#7-inside-a-payment-call-breaker-and-retry)
- [8. user-service: register and login](#8-user-service-register-and-login)
- [9. catalog-service: products](#9-catalog-service-products)
- [10. inventory-service: set stock, reserve, release](#10-inventory-service-set-stock-reserve-release)
- [11. payment-service: charge, get, refund](#11-payment-service-charge-get-refund)
- [12. Every endpoint in one table](#12-every-endpoint-in-one-table)

---

## 1. The whole trip: placing an order

`POST /api/orders` when everything works. Follow the numbers; the table below says what happens at each one.

```mermaid
flowchart TB
    USER(["Customer, with a JWT"])

    subgraph ORDER["order-service :8085"]
        OF["SecurityFilterChain"]
        OC["OrderController<br/>placeOrder()"]
        OS["OrderService<br/>placeOrder()"]
        OR["OrderRepository<br/>save()"]
        CC["CatalogClient<br/>getProduct()"]
        IC["InventoryClient<br/>reserveStock()"]
        PG["PaymentGateway<br/>charge()"]
        PC["PaymentClient<br/>chargePayment()"]
    end

    subgraph CATALOG["catalog-service :8081"]
        KC["ProductController<br/>getById()"]
        KS["ProductService<br/>getById()"]
        KR["ProductRepository<br/>findById()"]
    end

    subgraph INVENTORY["inventory-service :8083"]
        NF["SecurityFilterChain"]
        NC["InventoryController<br/>reserve()"]
        NS["InventoryService<br/>reserve()"]
        NR["StockItemRepository<br/>ReservationRepository"]
    end

    subgraph PAYMENT["payment-service :8084"]
        PF["SecurityFilterChain"]
        PT["PaymentController<br/>charge()"]
        PS["PaymentService<br/>charge()"]
        PR["PaymentRepository<br/>findByOrderId(), saveAndFlush()"]
    end

    ODB[("order_db<br/>:5436")]
    KDB[("catalog_db<br/>:5432")]
    NDB[("inventory_db<br/>:5434")]
    PDB[("payment_db<br/>:5435")]

    USER -->|"1"| OF -->|"2"| OC -->|"3"| OS

    OS -->|"4"| CC -->|"HTTP GET"| KC --> KS --> KR --> KDB
    OS -->|"5 and 8"| OR --> ODB
    OS -->|"6"| IC -->|"HTTP POST + JWT"| NF --> NC --> NS --> NR --> NDB
    OS -->|"7"| PG --> PC -->|"HTTP POST + JWT"| PF --> PT --> PS --> PR --> PDB

    style ORDER fill:#e3f2fd,stroke:#1565c0,color:#000
    style CATALOG fill:#f1f8e9,stroke:#558b2f,color:#000
    style INVENTORY fill:#fff8e1,stroke:#ef6c00,color:#000
    style PAYMENT fill:#fce4ec,stroke:#ad1457,color:#000
```

| Step | Where | What happens |
|---|---|---|
| 1 | `SecurityFilterChain` | Checks the JWT's signature, expiry and issuer |
| 2 | `OrderController.placeOrder` | `@Valid` checks the body; the email and the raw token are taken from the JWT |
| 3 | `OrderService.placeOrder` | The saga starts |
| 4 | `CatalogClient.getProduct` | Once per item: fetches the price, which is copied into the `OrderItem` |
| 5 | `OrderRepository.save` | The order and its items are saved as `PENDING` |
| 6 | `InventoryClient.reserveStock` | Once per item: stock goes down and a `RESERVED` row is written |
| 7 | `PaymentGateway.charge`, then `PaymentClient.chargePayment` | The gateway is the circuit breaker, the client makes the call. Charges the total: `COMPLETED` or `DECLINED` |
| 8 | `OrderRepository.save` | The final status is saved, and the caller gets a 201 |

Three things that are easy to miss:

- **The customer's own token travels along** to inventory and payment, so both check it again. Catalog has no security, so it gets no token.
- **No service touches another one's database.** The only way in is through its controller.
- **Every call to another service is tried up to 3 times** when the answer is "don't know". [Diagram 7](#7-inside-a-payment-call-breaker-and-retry) shows how.

---

## 2. What happens to every request first

The same in every service, before any of my own service code runs.

```mermaid
flowchart LR
    REQ(["HTTP request"]) --> SEC{"SecurityFilterChain<br/>token valid?"}
    SEC -->|"no"| E401["401"]
    SEC -->|"yes, or a public path"| VAL{"@Valid<br/>body valid?"}
    VAL -->|"no"| GEH["GlobalExceptionHandler"]
    VAL -->|"yes"| CTL["Controller"]
    CTL --> SVC["Service"]
    SVC --> REPO["Repository"]
    REPO --> DB[("Postgres")]
    SVC -->|"throws"| GEH
    GEH --> ERR["ProblemDetail<br/>400, 404, 409, 503"]
    CTL --> OK(["200, 201, 204"])

    style E401 fill:#ffcdd2,color:#000
    style ERR fill:#ffcdd2,color:#000
    style OK fill:#c8e6c9,color:#000
```

- **Public paths:** `/actuator/health` everywhere, and `/api/auth/**` in user-service. catalog-service has no security at all, so its requests start at `@Valid`.
- **Who checks the token:** `NimbusJwtDecoder`, built in `config/AuthnConfig` (`config/JwtConfig` in user-service). It uses the same secret user-service signs with, so nobody has to call user-service to check a token.
- **A 401 never reaches a controller**, so `GlobalExceptionHandler` doesn't see it.

---

## 3. How an order ends

Every way `OrderService.placeOrder` can finish.

```mermaid
flowchart TB
    START(["placeOrder()"]) --> CAT{"catalogClient<br/>.getProduct()"}
    CAT -->|"ProductNotFoundException"| N404["404<br/>nothing saved"]
    CAT -->|"RemoteServiceException"| N503["503<br/>nothing saved"]
    CAT -->|"price found"| SAVE["orderRepository.save()<br/>PENDING"]
    SAVE -->|"same product twice"| N409["409<br/>nothing saved"]
    SAVE --> RES{"inventoryClient<br/>.reserveStock()<br/>for each item"}
    RES -->|"StockUnavailableException<br/>or RemoteServiceException"| REL1["releaseAll()<br/>every item that was tried"]
    REL1 --> CAN["CANCELLED<br/>the customer has not paid"]
    RES -->|"all reserved"| PAY{"paymentGateway<br/>.charge()"}
    PAY -->|"COMPLETED"| CON["CONFIRMED"]
    PAY -->|"DECLINED, or<br/>CallNotPermittedException"| REL2["releaseAll()"]
    REL2 --> CAN
    PAY -->|"RemoteServiceException or<br/>PaymentRejectedException"| PEN["PENDING<br/>stock is kept, because the<br/>customer may have paid"]

    style CON fill:#c8e6c9,color:#000
    style CAN fill:#ffe0b2,color:#000
    style PEN fill:#fff9c4,color:#000
    style N404 fill:#ffcdd2,color:#000
    style N503 fill:#ffcdd2,color:#000
    style N409 fill:#ffcdd2,color:#000
```

`CONFIRMED`, `CANCELLED` and `PENDING` are all a **201**, because the order was created. The red boxes are errors, and no order exists afterwards.

`CallNotPermittedException` means the circuit breaker is open, so the charge was never sent. A `PENDING` order is sorted out later by [settle](#6-settling-a-pending-order).

---

## 4. Placing an order, in time order

The same call as diagram 1, read from top to bottom, with the undo steps.

```mermaid
sequenceDiagram
    autonumber
    actor U as Customer
    participant C as OrderController
    participant S as OrderService
    participant R as OrderRepository
    participant K as CatalogClient
    participant I as InventoryClient
    participant P as PaymentGateway

    U->>C: POST /api/orders + JWT
    C->>S: placeOrder(request, email, token)

    loop each item
        S->>K: getProduct(productId)
        K-->>S: ProductResponse with the price
    end
    S->>R: save(order) as PENDING
    R-->>S: order with its id

    loop each item
        S->>I: reserveStock(request, token)
        I-->>S: ReservationResponse
    end

    alt a reservation failed or timed out
        loop each item that was tried
            S->>I: releaseStock(orderId, productId, token)
        end
        S->>R: save(order) as CANCELLED
        S-->>C: OrderResponse CANCELLED
    else everything reserved
        S->>P: charge(request, token)
        alt COMPLETED
            P-->>S: PaymentResponse COMPLETED
            S->>R: save(order) as CONFIRMED
        else DECLINED
            P-->>S: PaymentResponse DECLINED
            loop each item
                S->>I: releaseStock(orderId, productId, token)
            end
            S->>R: save(order) as CANCELLED
        else circuit breaker is open, nothing was sent
            P--xS: CallNotPermittedException
            loop each item
                S->>I: releaseStock(orderId, productId, token)
            end
            S->>R: save(order) as CANCELLED
        else no clear answer
            P--xS: RemoteServiceException
            S->>R: save(order), still PENDING
        end
        S-->>C: OrderResponse
    end
    C-->>U: 201 with the order
```

---

## 5. Reading an order

`GET /api/orders/{id}`. No other service is involved.

```mermaid
sequenceDiagram
    actor U as Customer
    participant C as OrderController
    participant S as OrderService
    participant R as OrderRepository
    participant D as order_db

    U->>C: GET /api/orders/1 + JWT
    C->>S: getById(id, email from the JWT)
    S->>R: findByIdAndCustomerEmail(id, email)
    R->>D: SELECT orders joined with order_item (@EntityGraph)
    alt found
        D-->>S: Order with its items
        S-->>C: OrderResponse
        C-->>U: 200
    else missing, or someone else's order
        S--xC: OrderNotFoundException
        C-->>U: 404 from GlobalExceptionHandler
    end
```

---

## 6. Settling a pending order

`POST /api/orders/{id}/settle` finds out whether an old `PENDING` order was paid.

```mermaid
flowchart TB
    START(["settle()"]) --> FIND{"orderRepository<br/>.findByIdAndCustomerEmail()"}
    FIND -->|"missing, or<br/>someone else's"| N404["404"]
    FIND -->|"found"| OLD{"PENDING and older<br/>than 5 minutes?"}
    OLD -->|"no"| SAME["200, unchanged<br/>payment-service isn't asked"]
    OLD -->|"yes"| ASK{"paymentGateway.find()<br/>GET /api/payments/{orderId}"}
    ASK -->|"COMPLETED"| CON["CONFIRMED"]
    ASK -->|"DECLINED, or<br/>PaymentNotFoundException"| REL["releaseAll()"]
    REL --> CAN["CANCELLED"]
    ASK -->|"RemoteServiceException or<br/>CallNotPermittedException"| PEN["200, still PENDING<br/>try again later"]

    style CON fill:#c8e6c9,color:#000
    style CAN fill:#ffe0b2,color:#000
    style PEN fill:#fff9c4,color:#000
    style SAME fill:#fff9c4,color:#000
    style N404 fill:#ffcdd2,color:#000
```

- **Why 5 minutes:** a brand new order is also `PENDING` until it's charged. Asking too early would cancel an order that is about to be paid.
- **An open breaker means the opposite of diagram 3.** There, the charge was never sent, so the order is cancelled. Here, only the question was never sent, so the order is left alone.
- If two requests settle the same order at once, `@Version` lets one win and the other gets a 409.

---

## 7. Inside a payment call: breaker and retry

What happens between `OrderService` and payment-service, for both `charge()` and `find()`.

```mermaid
sequenceDiagram
    participant S as OrderService
    participant G as PaymentGateway<br/>@CircuitBreaker
    participant P as PaymentClient<br/>@Retryable
    participant X as payment-service

    S->>G: charge(request, token)
    alt breaker is open
        G--xS: CallNotPermittedException, nothing is sent
    else breaker is closed, or half-open with a test call left
        G->>P: chargePayment(request, token)
        loop up to 3 tries, about 200 ms apart
            P->>X: POST /api/payments
            X-->>P: an answer, an error, or a timeout
            Note over P: any clear answer ends the loop
        end
        alt clear answer
            P-->>G: PaymentResponse or PaymentRejectedException
            G-->>S: passed on, doesn't count as a failure
        else still don't know
            P--xG: RemoteServiceException
            G--xS: passed on, counts as one failure
        end
    end
```

- **The breaker is outside the retry.** So "refused" always means that nothing was sent for that call.
- **It opens** when at least 5 of the last 10 calls are in and half or more failed. After 30 seconds it lets 2 test calls through.
- `CatalogClient` and `InventoryClient` have the same retry, but no breaker.

---

## 8. user-service: register and login

Both are public, because this is where the token comes from.

```mermaid
sequenceDiagram
    actor U as Customer
    participant C as AuthController
    participant US as UserService
    participant AS as AuthService
    participant T as TokenService
    participant R as UserRepository

    Note over U,R: POST /api/auth/register
    U->>C: email, password
    C->>US: register(request)
    US->>R: existsByEmail(email)
    alt email already used
        US--xC: EmailAlreadyExistsException
        C-->>U: 409
    else new email
        US->>US: passwordEncoder.encode(password)
        US->>R: saveAndFlush(user)
        US-->>C: UserResponse
        C-->>U: 201
    end

    Note over U,R: POST /api/auth/login
    U->>C: email, password
    C->>AS: login(request)
    AS->>R: findByEmail(email)
    AS->>AS: passwordEncoder.matches(password, hash)
    alt wrong email or password
        AS--xC: InvalidCredentialsException
        C-->>U: 401
    else correct
        AS->>T: generateToken(user)
        T-->>AS: signed JWT, subject is the email
        AS-->>C: TokenResponse
        C-->>U: 200 with accessToken
    end
```

---

## 9. catalog-service: products

All five endpoints have the same shape.

```mermaid
flowchart LR
    U(["Caller, no token"]) --> C["ProductController"]
    C -->|"POST: create()"| S["ProductService"]
    C -->|"GET one: getById()"| S
    C -->|"GET all: list()"| S
    C -->|"PUT: update()"| S
    C -->|"DELETE: delete()"| S
    S --> R["ProductRepository"]
    R --> D[("catalog_db<br/>product")]
    S -->|"ProductNotFoundException"| G["GlobalExceptionHandler<br/>404"]

    style G fill:#ffcdd2,color:#000
```

---

## 10. inventory-service: set stock, reserve, release

```mermaid
sequenceDiagram
    participant X as Caller + JWT
    participant C as InventoryController
    participant S as InventoryService
    participant V as ReservationRepository
    participant K as StockItemRepository

    Note over X,K: PUT /api/inventory/{productId}
    X->>C: quantity
    C->>S: setStock(productId, quantity)
    S->>K: findById, then saveAndFlush
    C-->>X: 200

    Note over X,K: POST /api/inventory/reservations
    X->>C: orderId, productId, quantity
    C->>S: reserve(orderId, productId, quantity)
    S->>V: findByOrderIdAndProductId
    alt already reserved (a retry)
        S-->>C: the existing reservation
        C-->>X: 201, stock unchanged
    else new
        S->>K: findById(productId)
        alt product unknown
            S--xC: StockNotFoundException
            C-->>X: 404
        else not enough
            S--xC: InsufficientStockException
            C-->>X: 409
        else enough
            S->>K: saveAndFlush, stock goes down
            S->>V: saveAndFlush, RESERVED
            C-->>X: 201
        end
    end

    Note over X,K: DELETE /api/inventory/reservations/{orderId}/{productId}
    X->>C: ids in the path
    C->>S: release(orderId, productId)
    S->>V: findByOrderIdAndProductId
    alt never reserved
        S--xC: ReservationNotFoundException
        C-->>X: 404
    else already RELEASED
        C-->>X: 204, nothing changes
    else RESERVED
        S->>K: saveAndFlush, stock goes back up
        S->>V: saveAndFlush, RELEASED
        C-->>X: 204
    end
```

If two requests change the same stock row at once, `@Version` lets one win. The other gets `OptimisticLockingFailureException`. `reserve` and `release` then start again in a new transaction, up to 10 more times, and only answer 409 if they keep losing. `setStock` doesn't retry.

---

## 11. payment-service: charge, get, refund

```mermaid
sequenceDiagram
    participant X as Caller + JWT
    participant C as PaymentController
    participant S as PaymentService
    participant R as PaymentRepository

    Note over X,R: POST /api/payments
    X->>C: orderId, amount
    C->>S: charge(orderId, amount)
    S->>R: findByOrderId(orderId)
    alt already charged, same amount (a retry)
        C-->>X: 201 with the original payment
    else already charged, different amount
        S--xC: PaymentAmountMismatchException
        C-->>X: 409
    else new, up to 10000.00
        S->>R: saveAndFlush, COMPLETED
        C-->>X: 201
    else new, above 10000.00
        S->>R: saveAndFlush, DECLINED
        C-->>X: 201
    end

    Note over X,R: GET /api/payments/{orderId}
    X->>C: orderId in the path
    C->>S: getByOrderId(orderId)
    S->>R: findByOrderId(orderId)
    C-->>X: 200, or 404 if there is none

    Note over X,R: POST /api/payments/{orderId}/refund
    X->>C: orderId in the path
    C->>S: refund(orderId)
    S->>R: findByOrderId(orderId)
    alt no payment
        S--xC: PaymentNotFoundException
        C-->>X: 404
    else DECLINED
        S--xC: PaymentNotRefundableException
        C-->>X: 409
    else already REFUNDED
        C-->>X: 200, nothing changes
    else COMPLETED
        S->>R: saveAndFlush, REFUNDED
        C-->>X: 200
    end
```

order-service calls the first one when it places an order and the GET when it settles one. Refund works, but nothing uses it yet.

---

## 12. Every endpoint in one table

Read each row from left to right: that's the path the call takes.

| Endpoint | Controller | Service | Repository or client | Table |
|---|---|---|---|---|
| **user-service :8082** | | | | |
| `POST /api/auth/register` | `AuthController.createUser` | `UserService.register` | `UserRepository.existsByEmail`, `saveAndFlush` | `users` |
| `POST /api/auth/login` | `AuthController.login` | `AuthService.login`, `TokenService.generateToken` | `UserRepository.findByEmail` | `users` |
| **catalog-service :8081** | | | | |
| `POST /api/products` | `ProductController.create` | `ProductService.create` | `ProductRepository.saveAndFlush` | `product` |
| `GET /api/products/{id}` | `ProductController.getById` | `ProductService.getById` | `ProductRepository.findById` | `product` |
| `GET /api/products` | `ProductController.list` | `ProductService.list` | `ProductRepository.findAll` | `product` |
| `PUT /api/products/{id}` | `ProductController.update` | `ProductService.update` | `ProductRepository.findById`, `saveAndFlush` | `product` |
| `DELETE /api/products/{id}` | `ProductController.delete` | `ProductService.delete` | `ProductRepository.existsById`, `deleteById` | `product` |
| **inventory-service :8083** | | | | |
| `PUT /api/inventory/{productId}` | `InventoryController.stockUp` | `InventoryService.setStock` | `StockItemRepository.findById`, `saveAndFlush` | `stock_item` |
| `POST /api/inventory/reservations` | `InventoryController.reserve` | `InventoryService.reserve` | `ReservationRepository`, `StockItemRepository` | `reservation`, `stock_item` |
| `DELETE /api/inventory/reservations/{orderId}/{productId}` | `InventoryController.release` | `InventoryService.release` | `ReservationRepository`, `StockItemRepository` | `reservation`, `stock_item` |
| **payment-service :8084** | | | | |
| `POST /api/payments` | `PaymentController.charge` | `PaymentService.charge` | `PaymentRepository.findByOrderId`, `saveAndFlush` | `payment` |
| `GET /api/payments/{orderId}` | `PaymentController.getByOrderId` | `PaymentService.getByOrderId` | `PaymentRepository.findByOrderId` | `payment` |
| `POST /api/payments/{orderId}/refund` | `PaymentController.refund` | `PaymentService.refund` | `PaymentRepository.findByOrderId`, `saveAndFlush` | `payment` |
| **order-service :8085** | | | | |
| `POST /api/orders` | `OrderController.placeOrder` | `OrderService.placeOrder` | `OrderRepository.save`, `CatalogClient`, `InventoryClient`, `PaymentGateway` | `orders`, `order_item` |
| `GET /api/orders/{id}` | `OrderController.getOrderDetails` | `OrderService.getById` | `OrderRepository.findByIdAndCustomerEmail` | `orders`, `order_item` |
| `POST /api/orders/{id}/settle` | `OrderController.settle` | `OrderService.settle` | `OrderRepository.findByIdAndCustomerEmail`, `save`, `PaymentGateway`, `InventoryClient` | `orders`, `order_item` |
