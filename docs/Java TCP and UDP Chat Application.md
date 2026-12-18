# **TEAM TECHNICAL SPECIFICATION**

## **Java TCP and UDP Chat Application**

**Project Type:** Computer Networks and Data Communication  
**Programming Language:** Java  
**Team Size:** 5 Members  
**GUI Framework:** Java Swing  
**Database:** PostgreSQL

---

# **1\. Project Overview**

The project aims to develop two client-server chat applications using Java socket programming:

* TCP-based chat application.  
* UDP-based chat application.

Both applications allow multiple clients to communicate through a central server in one shared public chat room.

The system will include a graphical client interface, a separate server management dashboard, user authentication, and persistent message history.

The main learning objective is to understand and demonstrate the differences between TCP and UDP through practical implementation.

# **2\. System Architecture**

The system consists of three main components.

### **A. TCP Chat Application**

* Uses Java `Socket` and `ServerSocket`.  
* Supports multiple simultaneous clients.  
* Handles message receiving and broadcasting.  
* Manages individual client connections and disconnections.

### **B. UDP Chat Application**

* Uses Java `DatagramSocket`.  
* Supports multiple clients through datagram communication.  
* Registers clients using their IP addresses and ports.  
* Maintains an active-client registry.  
* Handles stale-client detection and disconnection.

### **C. Central Server Application**

* Uses Java Swing for its management dashboard.  
* Starts and stops TCP and UDP services independently.  
* Displays connected clients and their network information.  
* Coordinates cross-protocol message broadcasting.  
* Handles authentication and database operations.  
* Maintains the shared online-users list.

**Important:** TCP and UDP must have separate networking implementations, but both services share the same database, user accounts, public chat room, and central client-management logic.

# **3\. Client Application Requirements**

The client application will use Java Swing.

### **3.1 Protocol Selection**

Before entering the chat, users select:

* TCP  
* UDP

The application then opens the corresponding chat experience.

### **3.2 Authentication**

Users must be able to:

* Register using a username and password.  
* Log in using existing credentials.  
* Disconnect or log out.

Passwords must be stored as BCrypt hashes, never as plain text.

### **3.3 Chat Interface**

The chat window must contain:

* Main message display area.  
* Online-users panel.  
* Message input field.  
* Send button.  
* Current username.  
* Selected protocol and connection status.  
* Disconnect button.

TCP and UDP chat windows should share the same visual design.

# **4\. Server Dashboard Requirements**

One central Swing dashboard will manage both networking services.

### **Server Controls**

* Start TCP Server.  
* Stop TCP Server.  
* Start UDP Server.  
* Stop UDP Server.

### **Server Monitoring**

* TCP status.  
* UDP status.  
* Connected client list.  
* Client username.  
* Client IP address.  
* Client port.  
* Client protocol.

### **Activity Log**

* Server startup and shutdown.  
* Client registration and disconnection.  
* Messages received and broadcast.  
* Authentication events.  
* Database and server errors.

# **5\. Communication Rules**

### **5.1 Communication Model**

The application uses a client-server architecture.

* Clients communicate only with the server.  
* The server receives and broadcasts messages.  
* Clients do not communicate directly.  
* All users participate in one shared public chat room.  
* A message must appear on every connected client, including its sender.

### **5.2 Cross-Protocol Broadcasting**

TCP and UDP clients must communicate within the same shared room.

For example:

* A TCP client sends a message.  
* The server receives it through TCP.  
* The server broadcasts it to all TCP and UDP clients.  
* A UDP client sends a message.  
* The server receives it through UDP.  
* The server broadcasts it to all TCP and UDP clients.

### **5.3 Message Types**

The following message types will be used:

| Type | Purpose |
| ----- | ----- |
| REGISTER | Create an account |
| LOGIN | Authenticate a user |
| AUTH\_RESPONSE | Return authentication result |
| CHAT | Send a chat message |
| DISCONNECT | End a client session |
| USER\_LIST | Update online users |
| HISTORY | Retrieve previous messages |
| SYSTEM | Server notifications |

### **5.4 Message Format**

To prioritize simplicity, use structured text instead of JSON.

Proposed general format:

`TYPE|FIELD1|FIELD2|FIELD3`

Example:

`CHAT|15|Fenet|Hello everyone!`

Rules:

* Use `|` as the field separator.  
* Define escaping for special characters such as `|` and newlines.  
* TCP messages must have explicit message boundaries, using newline termination.  
* Each UDP datagram represents one complete message.  
* Both protocols must use the same logical message types and field definitions.

# **6\. Shared Java Data Structures**

All members must use common data structures to avoid integration problems.

### **6.1 Client**

| Field | Type | Purpose |
| ----- | ----- | ----- |
| userId | int | Database user ID |
| username | String | Display name |
| ipAddress | String | Client IP |
| port | int | Client port |
| protocol | String | TCP or UDP |

### **6.2 ChatMessage**

| Field | Type | Purpose |
| ----- | ----- | ----- |
| messageId | int | Message ID |
| senderId | int | Sender's user ID |
| senderName | String | Sender's username |
| content | String | Message content |
| timestamp | Timestamp | Message time |

### **6.3 ProtocolMessage**

| Field | Type | Purpose |
| ----- | ----- | ----- |
| type | MessageType | Message category |
| data | String | Associated message data |

These classes should be placed in the shared `model` package.

# **7\. Database Design**

**Database:** PostgreSQL  
**Connectivity:** JDBC

Only the server communicates directly with PostgreSQL.

### **7.1 Users Table**

| Column | Description |
| ----- | ----- |
| id | Primary key |
| username | Unique username |
| password\_hash | BCrypt password hash |
| created\_at | Registration timestamp |

### **7.2 Messages Table**

| Column | Description |
| ----- | ----- |
| id | Primary key |
| sender\_id | Foreign key to Users |
| content | Message content |
| created\_at | Message timestamp |

### **7.3 Connection Logs Table**

| Column | Description |
| ----- | ----- |
| id | Primary key |
| user\_id | Related user |
| ip\_address | Client IP |
| port | Client port |
| event | CONNECT or DISCONNECT |
| created\_at | Event timestamp |

### **7.4 Database Methods**

Member 5 must expose the following methods through DAO classes:

| Method | Responsibility |
| ----- | ----- |
| registerUser() | Create a user |
| authenticateUser() | Verify credentials |
| saveMessage() | Store a message |
| getMessageHistory() | Retrieve previous messages |
| saveConnectionLog() | Record connection events |

The exact Java method signatures and return types must be agreed upon before implementation.

# **8\. Concurrency and Client Management**

### **TCP**

* Each connected client is handled independently using Java threads.  
* Client disconnection must not affect other clients.  
* The server maintains a registry of active TCP clients.

### **UDP**

* The server uses a receiving loop to process datagrams.  
* Clients register with their username and network address.  
* The server maintains an active UDP client registry.  
* Heartbeats or timeouts identify stale clients.

### **Shared Management**

* The central server maintains a shared online-user view.  
* Both protocols update the same logical client registry.  
* Cross-protocol broadcasting must be coordinated centrally.

# **9\. Project Technology Stack**

| Component | Technology |
| ----- | ----- |
| Programming | Java |
| GUI | Java Swing |
| TCP | Socket / ServerSocket |
| UDP | DatagramSocket |
| Database | PostgreSQL |
| Database access | JDBC |
| Message format | Structured text |
| Password hashing | BCrypt |
| Concurrency | Java threads |
| Version control | Git and GitHub |

No unnecessary frameworks should be introduced. Implementation simplicity is a priority.

# **10\. Proposed Project Structure**

```
JavaChatApplication/
│
├── src/
│   ├── model/
│   │   ├── Client.java
│   │   ├── ChatMessage.java
│   │   └── ProtocolMessage.java
│   │
│   ├── common/
│   │   ├── MessageType.java
│   │   └── MessageParser.java
│   │
│   ├── client/
│   │   ├── ClientMain.java
│   │   ├── TCPClient.java
│   │   ├── UDPClient.java
│   │   └── gui/
│   │       ├── ProtocolSelectionFrame.java
│   │       ├── LoginFrame.java
│   │       ├── RegisterFrame.java
│   │       └── ChatFrame.java
│   │
│   ├── server/
│   │   ├── ServerMain.java
│   │   ├── TCPServer.java
│   │   ├── UDPServer.java
│   │   ├── ClientManager.java
│   │   ├── MessageBroadcaster.java
│   │   └── gui/
│   │       └── ServerDashboard.java
│   │
│   └── database/
│       ├── DatabaseConnection.java
│       ├── UserDAO.java
│       ├── MessageDAO.java
│       └── ConnectionLogDAO.java
│
├── database/
│   └── schema.sql
│
├── docs/
│   └── architecture.md
│
└── README.md
```

This is a proposed organization. Files can be adjusted during implementation as long as the agreed component interfaces are preserved.

# **11\. Team Responsibilities**

### **Member 1 – TCP Networking**

* TCP server and client networking.  
* Multiple simultaneous client connections.  
* Thread-based client handling.  
* TCP message receiving and broadcasting.  
* TCP connection and disconnection handling.  
* TCP testing.

### **Member 2 – UDP Networking**

* UDP server and client networking.  
* Client registration and registry.  
* UDP message receiving and broadcasting.  
* Timeout and disconnection handling.  
* UDP testing.

### **Member 3 – Client GUI**

* Protocol selection screen.  
* Login and registration screens.  
* Main chat interface.  
* Chat history display.  
* Online-users panel.  
* Message input and disconnect controls.  
* Integration with TCP and UDP networking.

### **Member 4 – Server Dashboard and Coordination**

* Server Swing dashboard.  
* TCP and UDP Start/Stop controls.  
* Server status and activity logs.  
* Connected-client monitoring.  
* Shared client management.  
* Cross-protocol message broadcasting.  
* Server integration.

### **Member 5 – Database and Authentication**

* PostgreSQL database design.  
* JDBC connectivity.  
* User registration and authentication.  
* BCrypt password hashing.  
* Message persistence and history retrieval.  
* Connection logs.  
* Database integration.

# **12\. Integration Rules**

All five members must follow these rules:

1. Use the agreed shared data structures.  
2. Use the agreed message types and field order.  
3. Do not create duplicate implementations of shared components.  
4. Do not allow clients to access the database directly.  
5. Use Git branches for individual contributions.  
6. Integrate through reviewed pull requests.  
7. Test individual components before integration.  
8. Coordinate changes to shared classes with the team.

# **13\. Testing and Demonstration**

### **Local Testing**

* Start the server application once.  
* Open at least three client instances.  
* Connect clients using `127.0.0.1`.  
* Test TCP and UDP separately.  
* Verify broadcasting and independent disconnection.

### **LAN Testing**

Example arrangement:

* Computer 1: Server and PostgreSQL.  
* Computer 2: Client 1\.  
* Computer 3: Client 2\.  
* Computer 4: Client 3\.

Proposed default ports:

* TCP: 5000  
* UDP: 5001

All computers must be on a reachable network, and Windows Firewall must permit the required traffic.

### **Final Demonstration Checklist**

* Start the central server application.  
* Start TCP and UDP services.  
* Connect at least three clients.  
* Demonstrate TCP messaging.  
* Demonstrate UDP messaging.  
* Demonstrate cross-protocol communication.  
* Disconnect one client while others continue.  
* Show client IP addresses on the server dashboard.  
* Demonstrate registration and login.  
* Demonstrate chat history.  
* Explain both networking implementations.  
* Compare TCP and UDP in connection, reliability, data transmission, and error handling.

# **14\. Scope Limitations**

The project will not include:

* Multiple chat rooms.  
* Private messaging.  
* File sharing.  
* Voice or video calls.  
* Advanced user roles.  
* Password recovery.  
* Complex frameworks.

The focus is on demonstrating Java TCP and UDP socket programming.

---

## **FINAL TEAM AGREEMENT**

All five members must treat this specification as the shared technical baseline.

**Main principle:** Build two clearly distinguishable networking implementations, connect them through one shared server architecture, and keep the application simple enough for every member to understand and explain.

