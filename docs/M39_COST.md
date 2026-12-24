# What VelocityConduit costs the proxy

Measured on 2026-12-24 with VelocityConduit 1.10.0 on Velocity 3.5.1 (build 615), Java 25.0.4, Windows 11, an Intel Core
Ultra 5 135H laptop with 16 GB of memory and `-Xmx768M`. Nothing else was on the proxy except the plugin that measures.
Your numbers will differ with your machine; the differences between the columns are what matters.

## Starting and waiting

Five starts of each kind, in turn. Each cell is the middle value, with the lowest and the highest.

| | Without | With | Difference |
|---|---|---|---|
| Start-up, until the proxy listens | 1.23 s (1.16 to 1.26) | 1.96 s (1.93 to 2.07) | 0.7 s |
| Memory for data, after a full collection | 13.4 MB (13.3 to 13.4) | 16.2 MB (16.2 to 16.2) | 2.8 MB |
| Memory for classes and compiled code | 34.2 MB (34.2 to 34.3) | 41.6 MB (41.2 to 42.3) | 7.4 MB |
| CPU time in 10 seconds with nobody on | 46 ms (15 to 78) | 62 ms (16 to 94) | too small to tell apart |

## One join

The time the proxy's join event spends in VelocityConduit, measured from inside the proxy, so the network is not in it.
Every trigger has one condition that holds and sends one chat message: all of them run, which is the worst case. 100
joins for each row, five players at a time, after 100 joins to warm up.

| Triggers that run on the join | Middle | 95 % are under | Longest |
|---|---|---|---|
| 0 | 0.05 ms | 0.12 ms | 0.5 ms |
| 10 | 0.5 ms | 1.1 ms | 1.3 ms |
| 100 | 3.0 ms | 4.6 ms | 7.0 ms |

Right after a start, before Java has compiled the code, joins are slower: with 10 triggers the very first took 23 ms, and
the middle of the first 20 was 9 ms.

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
