# What VelocityConduit costs the proxy

Measured on 2026-12-25 with the version after 1.10.1, the first that keeps its players in a database, on Velocity 3.5.1
(build 615), Java 25.0.4, Windows 11, an Intel Core Ultra 5 135H laptop with 16 GB of memory and `-Xmx768M`. Nothing else
was on the proxy except the plugin that measures.
Your numbers will differ with your machine; the differences between the columns are what matters.

## Starting and waiting

Five starts of each kind, in turn. Each cell is the middle value, with the lowest and the highest.

| | Without | With | Difference |
|---|---|---|---|
| Start-up, until the proxy listens | 1.45 s (1.41 to 1.59) | 2.37 s (2.21 to 2.49) | 0.9 s |
| Memory for data, after a full collection | 13.4 MB (13.3 to 13.4) | 16.4 MB (16.4 to 16.4) | 3.0 MB |
| Memory for classes and compiled code | 34.8 MB (34.3 to 34.8) | 42.8 MB (42.8 to 43.3) | 8.0 MB |
| CPU time in 10 seconds with nobody on | 32 ms (16 to 62) | 16 ms (15 to 62) | too small to tell apart |

Opening the database is about 0.14 s of the start-up. Version 1.10.0, measured the day before, needed 0.7 s and 10 MB more
than a proxy without it.

## One join

The time the proxy's join event spends in VelocityConduit, measured from inside the proxy, so the network is not in it.
Every trigger has one condition that holds and sends one chat message: all of them run, which is the worst case. 100
joins for each row, five players at a time, after 100 joins to warm up.

| Triggers that run on the join | Middle | 95 % are under | Longest |
|---|---|---|---|
| 0 | 0.1 ms | 0.25 ms | 1.1 ms |
| 10 | 0.5 ms | 0.9 ms | 1.1 ms |
| 100 | 2.9 ms | 5.1 ms | 6.5 ms |

Every one of these players was new to the proxy, so the database was asked about each of them.

Right after a start, before Java has compiled the code, joins are slower: with 10 triggers the very first took 52 ms, and
the middle of the first 20 was 8 ms.

## Many players who have ever joined

Only those who are needed are in memory. Measured without a proxy, in a process with 64 MB:

| Players who have ever joined | 100,000 | 500,000 |
|---|---|---|
| Opening the database at the start | 0.05 s | 0.2 s |
| Memory for the players | 5 to 7 MB | 5 to 8 MB |
| What a join asks and changes | under 0.1 ms; 99 % under 0.3 ms | the same |
| Saving 100 changed players, for which nobody waits | 3 to 4 ms; 99 % under 60 ms | the same |

## From an empty proxy to the first welcome

A person runs one command, opens the link, presses **Add**, chooses *First-join welcome*, answers three questions and
presses **Save**. A script doing the same on a real proxy needs 4.6 seconds from the command to the saved welcome, and
the next new player is greeted. How long a person needs is not known yet: that is a question for the first users (M39d).

## Not measured

- Memory while Weditor is open, and with hundreds of players online at once.
- Actions that wait for something else, such as moving a player or running another plugin's command.
- Other Java versions, Linux and Velocity 4.

## Measuring again

With nothing else busy on the machine (about four minutes):

```bash
mvn clean package
NODE_PATH=<tmp>/node-tools/node_modules node tools/check/real-proxy-acceptance.cjs cost
```

`presets` prints the time of the script in the third part. Set `VC_COST_STARTS=1` for a quick look.
