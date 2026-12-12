# GoTask — Real-Time Task Management API

**Tech:** Golang, PostgreSQL, GORM

## About
A full-featured task management backend API supporting authentication, task management and team collaboration.

## Features
- User authentication with JWT
- Create, update and delete tasks
- Deadlines and priorities
- Team collaboration
- Async notifications (e.g. email reminders) using goroutines

## Engineering
- PostgreSQL with GORM, database migrations and connection pooling
- Clean layered architecture: Handler → Service → Repository
- Unit and integration tests
