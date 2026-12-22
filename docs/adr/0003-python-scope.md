# 0003: C++ for the product, Python for PC tools and experiments

- **Status:** Accepted (Product Owner, 2026-12-22)
- **Date:** 2026-12-22
- **Feature:** project
- **Design doc:** none

## Context

Python was considered as the glue between the libraries on the phone and the PC. Android has no built-in
Python, and Python cannot be used on the audio thread.

## Options

| Option | For | Against |
|---|---|---|
| Python as glue on both platforms | Quick to write | A Python runtime inside the Android app; one more language layer over JNI |
| **Python on the PC only** | Quick experiments, nothing added to the app | Prototypes must be rewritten in C++ to ship |
| No Python | One language less | Slower experiments |

## Decision

The phone and the PC share the C++ libraries directly. Python is allowed for build and CI scripts, prototypes
and PC tools. Nothing the app needs to run may depend on Python.

## Consequences

If a feature needs a machine-learning model, its ADR must say how it runs without Python on the phone.
