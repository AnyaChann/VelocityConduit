# How do I…?

Find what you want to do. Each answer names the [preset](editor#presets) that does it. In Weditor, click that name and answer its questions; nothing is written before you press **Save**. The last sentence says how to take it further.

## Moving between servers

### Send players to a lobby with a command

[Lobby command](preset:lobby) makes `/lobby`. Name one lobby, or several with a comma between them, and choose which one comes first: the one with the fewest players, the first that answers, or any of them. A lobby that does not take the player is passed over. **Further:** give it a second name such as `hub` under **Aliases**.

### Open a menu with your servers

[Server menu](preset:server-menu) makes `/servers`: a chest with an item for each server and the number of players in it. **Further:** add an item for every other server; see [Menus](menus#a-menu).

### Keep players online when a server stops

[When a server stops](preset:server-stops) moves its players to another server instead of disconnecting them, and tells them why. A kick or a ban is left alone. **Further:** to do this for some servers only, add the condition [server](conditions#server) with their names; see also [the event](trigger-events#server-stopped).

### Give a server its own command

[Server shortcut](preset:server-shortcut) makes a command such as `/survival`. **Further:** set a **Permission** to keep the command for some players.

### Tell players where they are after a move

[Server-switch notice](preset:switch-notice) shows the server above the hotbar. **Further:** limit it to certain servers with **From servers** and **To servers**.

### Choose where new players begin

[New players begin elsewhere](preset:first-server) sends who comes for the first time straight to a tutorial, without a stop in the lobby. **Further:** any [condition](conditions) can choose the server: a permission, the version of the game, the address; see [The door](triggers#the-door).

## Greeting players

### Welcome someone who is here for the first time

[First-join welcome](preset:first-join) shows your network's name in big moving letters, plays a sound and sends a message, once for each player. **Further:** the [Welcome journey](preset:journey) spreads a starter kit, the rules and a tip over the first minutes, as a [chain](chains).

### Greet players who come back

[Welcome back](preset:welcome-back) types a line on the action bar each time they join. **Further:** set a **Cooldown** such as `12h` for those who come and go a lot.

### Greet staff, VIPs and others differently

[Greeting by rank](preset:rank-greeting) chooses one of three greetings by permission. **Further:** add branches of your own to **Choose**, with any [condition](conditions); see [One of several](actions#one-of-several).

### Wait until the player has logged in

[Welcome after login](preset:after-login) is for servers with a login plugin: the message comes after the login, not on the login screen. **Further:** any of your triggers can start the same way; see [Integrations](integrations).

### Announce who joins and leaves

[Join and leave messages](preset:join-leave) tells everyone. **Further:** a [permission](conditions#permission) condition keeps it to staff or VIPs.

### Let only some players in

[Closed, but not for everyone](preset:members-only) turns away all others with a message, and says so in the server list. **Further:** switch both triggers on and off with a [variable of the network](actions#values-for-the-whole-network) in place of the permission.

### Number every new player

[Number every new player](preset:player-count) says "player number 1204" to everyone. **Further:** `%global:players_ever%` shows the number in any other text; see [Values for the whole network](actions#values-for-the-whole-network).

### Reward players who come back

[Visit counter with a reward](preset:visit-reward) counts visits and runs a console command on the one you choose. **Further:** copy the second trigger for a bigger gift at another count, and let the first one start it too.

### Thank VIPs, voters and players with a new rank

[VIP thank-you](preset:vip-thanks) looks at a permission, [Vote thank-you](preset:vote-thanks) needs NuVotifier and [Rank-up message](preset:rank-up) needs LuckPerms. **Further:** add another action, such as a [sound](action-types#sound).

### Hand new players a book

[Guide book](preset:guide-book) opens by itself for who is new, and with `/guide` for everybody. **Further:** a line with only `---` begins another page; see [Books](menus#a-book).

### Say something to Bedrock players only

[Tip for Bedrock players](preset:bedrock-tip) sends a message only they get. **Further:** the same condition fits any other trigger.

## Telling everyone something

### Repeat a message every few minutes

[Repeating announcement](preset:announcement) goes to the whole network while enough players are online, and [Reminder on one server](preset:server-reminder) to one server. **Further:** to take turns between several messages, start one of several triggers with [run_random](action-types#run-random).

### Keep lines at the right side of the screen

[Sidebar for the network](preset:network-sidebar) shows the server, the players and the ping, and stays when somebody changes servers. **Further:** another sidebar for one server, or none there; see [Sidebars](menus#a-sidebar).

### Say something in big letters

[Big announcement](preset:headline) makes `/headline`: what staff type after it is shown to everyone in big letters, and stands in chat to read again. **Further:** open its title and choose another look; see [Animations](animations).

### Change the text in the server list

[Your line in the server list](preset:server-list) sets both lines, and another first line on days such as Christmas. **Further:** the number of players and the lines behind it are fields of the same action; see [Your line in the server list](triggers#your-line-in-the-server-list).

### Answer what players ask in the chat

[Answer a question in the chat](preset:chat-answer) watches for words such as "discord", and only the one who asked reads the answer. **Further:** add more words under **Words**.

### Celebrate many players at once

[Celebrate a full house](preset:milestone) tells everyone when 100 players are online, or any number you choose. **Further:** add a gift with [for each player](actions#for-each-player).

### Count down to an event

[Event countdown](preset:countdown) shows everyone a bar that runs out, and then the event in big letters. **Further:** add a [console command](action-types#console-command) at the end that opens it.

### Count down the seconds in big numbers

[Countdown in big numbers](preset:big-countdown) makes `/count 10` for staff. **Further:** put any action inside its **Repeat**; see [Again and again](actions#again-and-again).

### Warn before a restart

[Restart warning](preset:restart) warns at a set time, counts down on a bar, and says when it happens. **Further:** pick the **Days of the week**, and the **Time zone** if the machine's clock is not yours.

### Announce maintenance

[Maintenance notice](preset:maintenance) needs the Maintenance plugin. **Further:** maintenance of a single server has [its own event](trigger-events#maintenance-server-changed).

### Share a link: store, map, Discord

[Link](preset:link) answers a command with a text to click. **Further:** any message can hold a link; use **Link** above its text.

### Show the rules

[Rules with pages](preset:rules) is a short menu with a page for each part. **Further:** each page is a **subcommand**, so you can add as many as you like.

## Giving something

### Give an item on a server

[Gift on a server](preset:server-gift) runs a command such as `give` in the console of one of your servers, once for each player. VelocityConduit has to be in that server's `plugins` folder too; see [Commands on a server](actions#commands-on-a-server). **Further:** a **Cooldown** of `1d` in place of `once` makes it a daily gift.

### Draw a prize

[Prize draw](preset:prize-draw) makes `/draw`: it spins, and then one of three outcomes comes, some more often than others. **Further:** add a [command on a server](action-types#server-command) to a branch to hand out the prize, and change its **weight**.

## Staff

### Talk among staff

[Staff chat](preset:staff-chat) is a channel only staff write to and see. **Further:** give the command a one-letter alias.

### Send an alert to the whole network

[Staff alert](preset:staff-alert) shows one message to everyone. **Further:** the tag in front is part of its message; change its colour with the tools above the text.

### See kicks and punishments

[Tell staff about kicks](preset:kick-note) shows who a server kicked and why. [Punishment notice](preset:punishment) needs a supported punishment plugin; see [Integrations](integrations). **Further:** limit it to one server with the condition [server](conditions#server).

### Hear of a server that went down

[Know when a server goes down](preset:server-watch) tells your staff, writes it to the console, and says when the server is back. **Further:** with a condition such as `compare: "%server% = survival"` it is about one server only.

### Let players call for help

[Call the staff](preset:call-staff) makes `/helpme`: staff read the reason, hear a bell, and `logs/helpme.log` keeps it. **Further:** add a [link](action-types#message) staff can click to go to that server.

### Let players report something with a form

[Report form](preset:report-form) makes `/report`: a window with two fields. Staff read it at once, and `logs/reports.log` keeps it. **Further:** add a choice or a switch; see [Dialogs](menus#a-dialog).

### Let players write to each other across servers

[Private message](preset:private-message) works on any server of the network, and `/r` answers the last one. **Further:** a **Cooldown** slows down spam.

### Move those who are away from the keyboard

[Away from the keyboard](preset:away) takes who has done nothing for ten minutes to another server, and tells them when they are back. **Further:** put a [kick](action-types#kick) in place of the move, or only a message; see [Away and back](menus#away-and-back).

### Ask where a player is

[Where is a player](preset:find-player) makes `/find`: it names the server somebody is on, and a click takes staff there. **Further:** a command of the type [list](command-types#list) shows everyone who is online.

### Hide a command from players

[Hide a command](preset:hide-command) keeps a command such as `/plugins` for your staff. Others do not see it in the suggestions and cannot run it. **Further:** give it a **Message** to say why.

### Run a console command when the proxy starts

[When the proxy has started](preset:started) runs it each time. **Further:** other moments of the proxy are under [Trigger events](trigger-events).

## Working with what you made

### See it before players do

Press **Show me** on its page: the messages, titles and sounds appear for you alone, and nothing else is done. **Try it** says which steps would run for a player you name.

### Switch something off for a while

Use the switch at the top of its page. Its texts and settings stay as they are.

### Find out why something did not run

Open **Recent runs** on the trigger's page. It says when the trigger ran and, when it did not, which condition stopped it.

### Get an older version back

Open **Backups** and restore the file; see [Backups and recovery](backups). To move your work to another proxy, see [Export and import](import-export).

### Use something again with other answers

Choose **Save as preset** in its **⋮** menu. See [Save as preset](editor#save-as-preset).
