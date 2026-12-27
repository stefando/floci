# DynamoDB engine V2: the details

**An experimental engine is added that keeps the items of a DynamoDB table as bytes instead of objects.**
It is off by default, and `FLOCI_SERVICES_DYNAMODB_NATIVE_ENGINE=v2` turns it on. The answers are the same.

**One million items in 3 GiB of memory instead of 17, three times more requests per second, and no more pauses of 10 seconds.**

- **An item takes a third of the memory or less.** 250,000 items are 662 MiB of living data instead of 1,930.
- **Bytes are small, and they compress well. Objects do neither.** Old versions and backups take four times less as plain bytes. The records of disabled streams are compressed, and take 16 times less.
- **A container with 2 GB takes more than 1,000,000 items instead of about 125,000,** when a table is filled until floci gives up. With default settings, items of 1.3 KB and three indexes.
- **The garbage collector has little to walk through.** Today it takes more than half of the time while a table is filled.

## How was it measured?

**With two stress tests, on five servers at the same time.** Each one had 25 runs, with eight clients per run.

| | The night: 13 hours | The day: 4 hours |
|---|---:|---:|
| Requests | **765 million** | **178 million** |
| Answers checked | **843 million** | **188 million** |
| Requests to `v2` alone | 426 million | 98 million |
| Crashes | **0** | **0** |

- **Every answer was checked** against what the clients had written. In the night, a third of the items in the runs with streams and point-in-time recovery was never rewritten, so their data was 12 hours old at the end.
- **The night was the endurance test,** with an earlier version of `v2`. Two of its 25 runs ended early, one with `v1` and one with `v2`: the test found half a transaction after a forced restart in `wal` mode. See "One known gap" below.
- **The day was the final test,** with all fixes from the night. All 25 runs passed. The numbers below are from the day.
- **456 fresh starts** for the numbers with 1, 2, 4 and 8 CPUs.
- **More than 1,800 rounds of a small test suite.**
- **The servers:** ARM, 16 CPUs each (AWS Graviton4). Every floci had its own limit of CPUs and memory. In the test by day it was the same for all versions.

## What came out?

**Four hours of mixed reads and writes in `memory` mode.**
Release builds of the native image on ARM, 1 CPU each, and the same memory limit for both in every row: 8, 8, 24, 40 and 24 GB.
The share is the sum of all garbage collection pauses, divided by the running time.
`main` is commit `471aa39e14`. `v2` was measured before it was moved onto a newer `main`. The small fixes since then do not touch what is measured here.
About 5% is what this collector aims for. `v2` reaches it, `main` cannot with a large table.

| Items in the table | Peak memory, `main` | Peak memory, `v2` | Requests/s, `main` | Requests/s, `v2` | GC pauses, share of the run, `main` | GC pauses, share of the run, `v2` | Longest pause, `main` | Longest pause, `v2` |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| 100,000 | 2,305 MiB | **563 MiB** | 657 | **792** | 16% | **5%** | 1.1 s | **0.06 s** |
| 250,000 | 5,611 MiB | **1,121 MiB** | 606 | **785** | 22% | **5%** | 2.7 s | **0.06 s** |
| 500,000 | 8,875 MiB | **1,757 MiB** | 513 | **761** | 33% | **5%** | 5.5 s | **0.06 s** |
| 1,000,000 | 17,096 MiB | **3,118 MiB** | 243 | **746** | 68% | **5%** | 10.5 s | **0.07 s** |
| 250,000 with streams and point-in-time recovery | 7,920 MiB | **2,032 MiB** | 729 | **1,429** | 8% | **5%** | 5.3 s | **0.4 s** |

- **`v2` has the same speed from the first minute to the last.** `main` starts slowly with up to 500,000 items and gets faster over hours, because its heap grows.
- **`v1` stores items like `main`,** and had 526 requests per second with 250,000 items where `main` had 606. When the heap of a run grows is partly luck, so small differences in this table mean little.
- **`v2` also runs 250,000 items with 1 GB:** 709 requests per second, 716 MiB at most.
- **The slowest requests with point-in-time recovery are restores:** up to 21 seconds with `main`, 19 with `v2`.

**With more CPUs:** a fresh floci with 60,000 items in one table, the median of 38 rounds, requests or items per second.

| Per second | | 1 CPU | 2 CPUs | 4 CPUs | 8 CPUs |
|---|---|---:|---:|---:|---:|
| New items | `main` | 4,756 | 5,879 | 6,292 | 6,360 |
|  | `v2` | **8,819** | **14,423** | **19,246** | **21,164** |
| `UpdateItem` | `main` | 1,732 | 4,199 | 4,095 | 4,147 |
|  | `v2` | **2,257** | **4,565** | **9,026** | **13,681** |
| `GetItem` | `main` | 2,873 | 6,429 | 8,840 | 11,897 |
|  | `v2` | **3,504** | **7,148** | **12,039** | **17,286** |
| Counts of 800 items | `main` | 256 | 526 | 1,023 | 1,937 |
|  | `v2` | **1,206** | **2,493** | **5,014** | **8,584** |

**A small test suite:** about 87 tests per second with both. At the end floci holds 121 MiB with `main` and 47 MiB with `v2`.

### Where does it stand?

- **`memory` mode is what it is built and tuned for.**
- **The disk modes work, but they are not tuned for it yet.** They gain from the smaller items already. The numbers are below.
- **Point-in-time recovery and `wal` do not mix well,** neither today nor with `v2`.
- **Reading the files back at a start is not faster than today.** With a large table it is slower. All gains in speed are about a floci that is running. See the price below.
- **The follow-up is V2.1:** the start and the disk modes are adjusted to `v2`, and measured again after that. It is not part of this PR.

### What does the flag give?

- **Less memory for items,** see above.
- **Less memory for history.** An old version kept by point-in-time recovery takes 2 KB instead of 9 KB, an item in a backup 1.6 KB instead of 6.7 KB. These are plain bytes, not compressed.
- **Faster large reads from memory.** Counting 800 items needs four times less CPU, a Query of 19 items about 20% less.

### What changes without the flag?

- **Less memory after a table is deleted or its stream is disabled.** The stream stays readable for 24 hours, as on AWS, and these records are compressed now: 60,000 records of 60 deleted tables take 18 MiB instead of 284.
- **A small fix for stream records,** see AWS Compatibility.
- **The items are kept as before.** The code moved to the package `v1`, behind an interface.

### How to go back?

The flag is removed and floci is restarted.
Each engine opens what the other saved, in every storage mode, so nothing is lost in either direction.

### What does it cost?

- **About 2,300 more lines,** most of them in the package `v2`, next to the code of today.
- **Single requests gain little when memory is plenty.** With the JVM build and a large heap, `UpdateItem` was equal and the others gained a few percent. The gain in the tables above comes from the collector, in a native image with one CPU.
- **A slower start with a large table on disk,** see the next section. With 2,000 items there is no difference.
- **An index that is added to an existing table** writes all items of that table again, once.

### What about the modes that save to disk?

The way they save is the one of today. Only loading was adjusted, and only with one file per table: each item becomes bytes while its file is read. The rest is V2.1.
The table shows a running floci, two hours each, the start is not included. 1 CPU, requests per second:

| Storage mode | `main` | `v2` |
|---|---:|---:|
| `hybrid`, 250,000 items, one file per table | 351 | **644** |
| `wal`, 250,000 items, one file per table | 263 | **642** |
| `persistent`, 2,000 items, one file for all tables | 77 | **327** |
| `persistent`, 2,000 items, one file per table | 10 | **31** |

**The start after a forced restart,** 250,000 items, one file per table, 1 CPU. The time is the median until floci answers again, the memory is the peak of the whole run with its restarts:

| | `main` | `v2` |
|---|---:|---:|
| `hybrid`, answers again after | **15.9 s** | 18.6 s |
| `wal`, answers again after | **19.0 s** | 21.0 s |
| `hybrid`, peak memory | 4,294 MiB | **1,338 MiB** |
| `wal`, peak memory | 4,450 MiB | **1,324 MiB** |

- **The default layout, one file for all tables, starts slower:** about 14 seconds instead of 9 with 250,000 items, measured on another machine. All items are in memory as objects first, and become bytes after that.
- **`persistent` was measured on a RAM disk.** On a network disk of 500 MB per second, the disk was the limit and not floci.
- **Not measured in this run:** point-in-time recovery together with a disk mode, and large tables in the default layout.

> [!IMPORTANT]
> **Open question: which of these modes matter, and what should they promise?**
> For example, whether `wal` has to keep a transaction whole after a forced restart, and whether point-in-time recovery is expected to work well with it.
> The answer decides what is adjusted first.

### How does it work?

**Writing**

- ✓ An item is written once, as JSON, to the end of the newest block of its table.
- ✓ The table and its indexes are B+ trees that hold positions, not objects.
- ✓ A write becomes visible in one single step, in the table and all its indexes.

**Reading**

- ✓ A reader keeps the version it started with, and takes no lock. Readers never wait.
- ✓ The stored bytes are copied straight into the answer.
- ✓ Objects are built only for what an expression looks at.

**Cleaning up**

- ✓ A deleted or replaced item leaves a hole.
- ✓ Later writes empty the blocks with many holes, a few at a time.

### How to read it?

It is a big PR on purpose: the interface alone shows no reason to exist, and the engine alone has no place to go.
Seven commits, and each one builds. The first three prepare the ground and end with the interface. The fourth is the engine, the last three save more memory.

1. `fix`: streams receive the item of a `PutItem` as it is stored, with its numbers normalized. The one change of behavior.
2. `refactor`: item keys and legacy conditions move out of `DynamoDbService`.
3. `refactor`: the items of a table go behind the interface `DynamoDbTableItems`. The code of today moves to `v1`.
4. `feat`: the package `v2` and its flag, off by default. Almost only additions.
5. `perf`: the records of disabled streams are compressed. It works with both engines.
6. `perf`: with one file per table, the store keeps only the keys of the items, and `v2` has each item once.
7. `perf`: with one file per table, each item becomes bytes while its file is read, so a start needs less time and memory.

`DynamoDbTableItems` and `DynamoDbBlockItems` are the best places to start.

> [!NOTE]
> **Commit 5 does not depend on the flag.**
> It works with both engines, and can go into a PR of its own.

## AWS Compatibility

No answer is changed, except in the first commit: a stream record of a `PutItem` had the number as it was sent (`01.50`), and has it now as it is stored and returned by `GetItem` (`1.5`).

## How is it tested?

- **All DynamoDB, storage and CloudWatch tests were run with each engine as the default:** about 13,770 tests each, no failures.
- **In CI, both engines stay covered:** the unit tests of the items and indexes are run for each. The classes `DynamoDbBlockEngine...Test` run about 2,700 more tests a second time with `v2`: nearly all integration tests, and those of the service and its request handler.
- **One contract for both:** `DynamoDbTableItemsTest` and the index tests are run for each engine and compared with a sorted list.
- **Concurrency:** in `DynamoDbEngineStressTest`, writers, readers and stream readers share a table, and every writer knows what the table must hold.
- **Point-in-time recovery:** weeks of random writes on a clock moved by the test, and a restore to every moment in between.
- **Changing the engine:** 20 cases of saving with one engine and opening with the other, some of them after a forced restart.
- **Not covered:** real AWS.

### What happens when the plug is pulled?

By default, floci keeps everything in memory. The storage modes `persistent`, `hybrid` and `wal` also save to disk, so that the data is still there after a restart.

**So the plug was pulled on purpose:** floci was stopped without a warning (`docker kill -s KILL`), while eight clients were reading and writing, and started again. Then the data was compared with what the clients knew.

| Forced restarts | The night | The day | The start test, 75 minutes |
|---|---:|---:|---:|
| All engines | 7,392 | 798 | 96 |
| `v2` alone | 2,581 | 266 | 96 |

The results of `v2` in the final test and the start test:

| Storage mode | Forced restarts | What must be there after the restart | Wrong answers |
|---|---:|---|---:|
| `persistent` | 234 | every confirmed write | **0** |
| `wal` | 64 | every confirmed write | **0** |
| `hybrid` | 64 | everything except the last writes, which are saved a little later | **0** |

- ✓ A write that was running at that moment is there or not, but never as a broken mix.
- ✓ No server was harmed permanently.

**One known gap: a forced restart can leave half a transaction.**

- It is not new: the code that saves a transaction is the one of `main`, and it is not changed here.
- In `persistent` with one file per table, it happened once in 117 restarts of `main`, three times in 117 of `v1`, and not in 117 of `v2`.
- In `wal`, it was seen in the night, with the earlier version: once in 1,026 restarts of `v2`, and once in 172 of `v1`.

**Not covered: a power cut of the whole machine.** Only floci was stopped, and the operating system lived on.

### How to repeat the memory numbers?

Fill a table with `FLOCI_SERVICES_DYNAMODB_NATIVE_ENGINE=v1`, and again with `v2`, and compare the last line of `jcmd <pid> GC.class_histogram`.
