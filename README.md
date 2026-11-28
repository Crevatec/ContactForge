# ContactForge
Personal contact management and cleanup app for Android (Kotlin + Jetpack Compose).

Features: contact viewer with source filters, full backup (.vcf/.csv),
rename with preview, bulk delete, manual merge (backup-gated).

Safety: contacts are never auto-merged. You choose what to merge or delete,
and Delete/Merge stay locked until a full backup is saved.

## About

ContactForge is a personal contact management and cleanup tool for Android,
built by CREVATEC. It was made for people whose contacts are scattered across
Google, SIM and messaging apps, with duplicate names, emojis and inconsistent labels.

### What it does
- Reads contacts and shows where each one is stored (Google, SIM, phone)
- Hides WhatsApp/Telegram mirror contacts so you only edit real ones
- Searches by name or number, with source filters
- Saves a full backup (.vcf) and a readable list (.csv)
- Renames contacts with a before/after preview
- Deletes selected contacts
- Merges contacts that you choose, keeping all numbers and emails

### Principles
- You decide. Nothing is ever merged or deleted automatically.
- Backup first. Delete and Merge stay locked until a full backup is saved.
- Your data stays on your phone. The app has no server and no internet access.

### Tech
Kotlin · Jetpack Compose · Android ContactsContract API

### Roadmap
Bulk cleanup rules (emojis, capitalisation, Mum/Mummy), duplicate suggestions,
SIM-to-Google copy, undo.

Built by CREVATEC.
