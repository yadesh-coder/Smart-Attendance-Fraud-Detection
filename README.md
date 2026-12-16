# 🛡️ Smart Attendance Fraud Detection

> A secure, microservice-based smart attendance platform that combines **face verification**, **geolocation**, **device fingerprinting**, and **AI-based fraud detection** to identify suspicious attendance patterns.

![License](https://img.shields.io/badge/license-MIT-green)
![Java](https://img.shields.io/badge/Java-17%2B-orange)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-Microservices-brightgreen)
![Python](https://img.shields.io/badge/Python-3.10%2B-blue)
![MySQL](https://img.shields.io/badge/MySQL-8.0%2B-blue)
![Vite](https://img.shields.io/badge/Frontend-Vite-purple)

---

## 📖 Overview

Traditional attendance systems are easy to exploit: proxy attendance, buddy punching, and fake locations go undetected. **Smart Attendance Fraud Detection** solves this by verifying *who* is marking attendance, *where* they are, and *which device* they are using, then running the signals through a fraud detection engine backed by a machine learning service.

---

## ✨ Key Features

- 🧑‍💼 **Face Verification** – confirms the identity of the person marking attendance
- 📍 **Geolocation Validation** – ensures attendance is marked from an allowed location
- 📱 **Device Fingerprinting** – detects shared or suspicious devices
- 🤖 **AI-Based Fraud Detection** – an ML service flags abnormal attendance patterns
- 🔐 **Authentication & Role Management** – dedicated auth service with separate faculty and student services
- 🧩 **Microservice Architecture** – independently deployable services behind an API gateway with service discovery
- 🖥️ **Modern Web Frontend** – fast Vite-powered UI

---

## 🏗️ Architecture

The backend is a suite of Spring Boot microservices registered with Eureka and exposed through a single API Gateway.

| # | Service | Path | Port | Purpose |
|---|---|---|---|---|
| 1 | Eureka Server | `backend/eureka-server` | 8761 | Service discovery |
| 2 | API Gateway | `backend/api-gateway` | 8081 | Single entry point / routing |
| 3 | Auth Service | `backend/auth-service` | 8082 | Authentication & authorization |
| 4 | Faculty Service | `backend/faculty-service` | 8083 | Faculty management |
| 5 | Student Service | `backend/student-service` | 8084 | Student management |
| 6 | Attendance Service | `backend/attendance-service` | 8085 | Attendance records |
| 7 | Face Service | `backend/face-service` | 8086 | Face verification |
| 8 | Device Service | `backend/device-service` | 8087 | Device fingerprinting |
| 9 | Location Service | `backend/location-service` | 8088 | Geolocation checks |
| 10 | Fraud Service | `backend/fraud-service` | 8089 | Fraud rules & decisioning |
| 11 | ML Service | `backend/ml-service` | 8090 | AI-based anomaly detection |
| 12 | Frontend | `frontend` | 3000 | React + Vite web application |

```
                      ┌────────────┐
   Frontend (3000) ──▶│ API Gateway│──▶ Auth · Faculty · Student · Attendance
                      │   (8081)   │──▶ Face · Device · Location
                      └─────┬──────┘──▶ Fraud ──▶ ML Service
                            │
                      Eureka Server (8761)
```

---

## 📁 Project Structure

```
Smart-Attendance-Fraud-Detection/
├── .github/workflows/     # CI workflows
├── backend/               # Microservices (Spring Boot + ML service)
├── frontend/              # Vite web app
├── tests/                 # Test suite
├── LICENSE
└── README.md
```

---

## 🛠️ Tech Stack

- **Backend:** Java 17+, Spring Boot, Spring Cloud (Eureka, API Gateway), Hibernate/JPA, Maven
- **ML Service:** Python 3.10+, FastAPI, scikit-learn (Isolation Forest), InsightFace
- **Frontend:** React, JavaScript (JSX), Vite, Tailwind CSS (Node.js 18+)
- **Database:** MySQL 8.0+
- **CI:** GitHub Actions

---

## 🚀 Getting Started

### Prerequisites

- Node.js (v18+)
- Java (v17+)
- Maven
- Python (v3.10+)
- MySQL (v8.0+) running on port `3306`

### 1. Clone the repository

```bash
git clone https://github.com/yadesh-coder/Smart-Attendance-Fraud-Detection.git
cd Smart-Attendance-Fraud-Detection
```

### 2. Set up the databases

Run the following in MySQL:

```sql
CREATE DATABASE IF NOT EXISTS attendance_auth_db;
CREATE DATABASE IF NOT EXISTS attendance_faculty_db;
CREATE DATABASE IF NOT EXISTS attendance_student_db;
CREATE DATABASE IF NOT EXISTS attendance_db;
```

> Tables are created automatically on startup via Hibernate (`hibernate.ddl-auto=update`).

### 3. Start the services (in this order)

1. Eureka Server – `backend/eureka-server` (8761)
2. API Gateway – `backend/api-gateway` (8081)
3. Auth Service – `backend/auth-service` (8082)
4. Faculty Service – `backend/faculty-service` (8083)
5. Student Service – `backend/student-service` (8084)
6. Attendance Service – `backend/attendance-service` (8085)
7. Face Service – `backend/face-service` (8086)
8. Device Service – `backend/device-service` (8087)
9. Location Service – `backend/location-service` (8088)
10. Fraud Service – `backend/fraud-service` (8089)
11. ML Service – `backend/ml-service` (8090)

### 4. Run the frontend

```bash
cd frontend
npm install
npm run dev
```

Open **http://localhost:3000** in your browser.

---

## 🔍 How Fraud Detection Works

1. A user marks attendance from the web app.
2. The **Face Service** verifies identity.
3. The **Location Service** validates the user's position.
4. The **Device Service** records and checks the device fingerprint.
5. The **Fraud Service** combines these signals and consults the **ML Service**.
6. Suspicious patterns are flagged for review.

---

## 🤝 Contributors

- [@yadesh-coder](https://github.com/yadesh-coder)
- [@Visothan](https://github.com/Visothan)

Contributions, issues, and feature requests are welcome!

---

## 📄 License

This project is licensed under the [MIT License](LICENSE).
