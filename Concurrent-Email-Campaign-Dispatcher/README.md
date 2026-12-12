# Concurrent Email Campaign Dispatcher — High-Performance Bulk Mailing Engine

**Tech:** Golang

## About
A high-performance bulk email sending engine built purely in Golang using goroutines and channels. Zero-dependency and concurrent by design.

## Features
- Safely sends up to 500 emails per minute
- HTML email templates
- Credentials via environment variables
- Panic recovery so one failed email doesn't crash the whole system
