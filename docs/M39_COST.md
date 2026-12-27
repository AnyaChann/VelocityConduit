# What VelocityConduit costs the proxy

Measured on 2026-12-25 with 1.10.2, the first version that keeps its players in a database, on Velocity 3.5.1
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

## 300 players at once

300 real connections on a proxy with `-Xmx512M`, each a small client that joins, stays and reads its chat. The database
knows 100,000 players from before, and 100 triggers are on: 10 send a line on every join if a condition holds, 10 wait
until something is true for a player, 10 send reminders, and 70 wait for something that does not happen here. Three
rounds of each kind, in turn. Each cell is the middle value, with the lowest and the highest; the differences were taken
before rounding.

| | Without | With | Difference |
|---|---|---|---|
| Memory for data with nobody on | 13.4 MB (13.4 to 13.4) | 16.7 MB (16.7 to 16.8) | 3.4 MB |
| with all 300 on | 16.8 MB (16.7 to 16.8) | 23.3 MB (23.3 to 23.3) | 6.5 MB |
| after they have left | 14.2 MB (14.2 to 14.2) | 20.3 MB (20.3 to 21.1) | 6.1 MB |
| after they came and left once more | 14.4 MB (14.4 to 14.5) | 20.6 MB (20.6 to 21.4) | 6.2 MB |
| Memory for classes and compiled code | 45.9 MB (45.8 to 46.0) | 56.8 MB (56.7 to 57.4) | 10.9 MB |
| CPU time in 10 seconds with all 300 on | 375 ms (328 to 422) | 171 ms (109 to 235) | too small to tell apart |
| CPU time for 300 joins right after a start | 11.1 s (10.5 to 11.5) | 16.2 s (15.8 to 17.1) | 5.2 s |
| CPU time for 300 joins once Java has warmed up | 6.2 s (5.5 to 6.3) | 8.0 s (7.7 to 9.6) | 1.8 s |

- **Joining:** each join spent 1.6 ms in VelocityConduit right after a start (95 % under 5.5 ms) and 0.7 ms later (95 %
  under 1.3 ms), with ten triggers that all run. All 300 were on after 12.3 seconds with the plugin and 11.3 without it.
  Most of that is the pace of the clients, which run on the same laptop and have ten more lines each to read.
- **Reminders:** ten that are due for everybody in the same second reach the last player within 0.1 s. In 20 seconds,
  12,000 such lines took 1.5 s of CPU time. The smallest plugin that can send them needs 1.1 s.
- **Nothing lost, nothing twice:** every player got each line once and with their own name, on every join and in 18,000
  lines of reminders.
- **Leaving:** about 3 MB stay in memory once everybody has left, and a second visit of all 300 added 0.3 MB. The list of
  recent runs, which ends at 5,000 lines, is 2 to 3 MB when it is full.
- **Weditor**, open on a trigger with all 300 players to choose from: 3 MB more for data, 3 MB for classes, and 0.1 s of CPU
  time in 10 seconds.
- **The first start** with this version moved the 100,000 players from `state.json` into the database, with the same 512 MB.

## An animation that many players see

Measured on 2026-12-27 on the same laptop, with the version that brought animations (M41): 300 and then 1,000 real
connections on a proxy with `-Xmx512M`, all shown the same title at the same time, 15 seconds each, once Java has warmed up.
What the proxy needs with nothing playing is taken off. The laptop has 18 logical cores.

| | 300 players | 1,000 players |
|---|---|---|
| A text that stands still | 2 % of one core or less | 7 % of one core |
| A title whose letters all change their colour 20 times a second, the dearest there is | 113 % of one core, 6 % of the processor | 324 % of one core, 18 % of the processor |
| How many moments of it each player gets in a second | 20 | 15 |

- **It is the sending that costs,** about 190 to 230 µs for each message: a small part of that in the plugin's own thread, the
  rest in the proxy's network threads. A long text costs hardly more than a short one. On Windows, Velocity says at its start
  that it uses Java's own compression and ciphers. It has faster ones for Linux, but this was not measured there.
- **There is a stop.** The plugin looks at how long the sending takes: for all animations together 1 ms in each 50 ms for every
  core of the machine, and 20 ms at most. With the network threads that is a fifth of the processor. When it is not enough,
  all players get fewer moments of the animation; its words and its times stay the same.

## From an empty proxy to the first welcome

A person runs one command, opens the link, presses **Add**, chooses *First-join welcome*, answers three questions and
presses **Save**. A script doing the same on a real proxy needs 4.6 seconds from the command to the saved welcome, and
the next new player is greeted. How long a person needs is not known yet: that is a question for the first users (M39d).

## Not measured

- More than 300 real connections, apart from an animation. With 1,000 simulated players, the look at the triggers every
  second takes 0.9 ms.
- Actions that wait for something else, such as moving a player or running another plugin's command.
- Other Java versions, Linux and Velocity 4.

## Measuring again

With nothing else busy on the machine:

```bash
mvn clean package
NODE_PATH=<tmp>/node-tools/node_modules node tools/check/real-proxy-acceptance.cjs cost     # about four minutes
NODE_PATH=<tmp>/node-tools/node_modules node tools/check/real-proxy-acceptance.cjs crowd    # 300 players, about seven minutes
NODE_PATH=<tmp>/node-tools/node_modules node tools/check/real-proxy-acceptance.cjs audience # an animation for 300, two minutes
```

`presets` prints the time of the script that adds the first welcome. Set `VC_COST_STARTS=1` or `VC_CROWD_ROUNDS=1` for a
quick look, and `VC_CROWD_PLAYERS` for another number of players. `crowd` needs playwright as well, and a laptop must not go
to sleep while it runs.
