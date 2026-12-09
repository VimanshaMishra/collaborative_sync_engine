# Load-test results

This directory is the destination for k6 summaries and run notes produced against
a real deployment. It is intentionally empty in the repository.

Generated files are ignored by git:

```
loadtest/results/*
!loadtest/results/README.md
!loadtest/results/.gitkeep
```

Do not commit invented numbers or copy a summary from a different machine.
Record the commit SHA, image tags, topology, hardware, command line, and k6
version alongside any result. See [`../README.md`](../README.md) for the
procedure and interpretation guidance.
