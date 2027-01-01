# M42 — One surface, a Wiki outline and a creator with room: Scope

**Status:** Done, released as 1.13.0 (2026-12-29). The plan and, after several rounds, the mockup were approved the same day.
Section 8 says what was built.
**Credit:** the owner had the idea of the line, drew where it goes and took every decision on how it looks; Claude Opus 5.6
(Anthropic) wrote this document, designed the details and built it. The commit of M42 names it as co-author.
**Milestone:** M42.
**Audience:** Project owner, contributors.
**Primary outcome:** Weditor shows the work and not the boxes around it, a long Wiki page says where its reader is, and an
animation is made without scrolling for its settings.

| Part | What it is |
|---|---|
| **M42a** | this document and a mockup to click through |
| **M42b** | one surface: no cards on any page, and a top bar of icons |
| **M42c** | *On this page* in the Wiki: a column that follows the reader |
| **M42d** | the creator of animations: the time, the settings, the examples and the frames |
| **M42e** | documents, pictures and the full run of checks |

Only what is seen changes. Commands, triggers, actions, the API, the chat editor and everything that runs in the proxy stay as
they are; `config.yaml` gets one new part, how Weditor looks (section 2, 10).

## 1. Where it stands

- **Boxes in boxes.** Each part of a command is a card with a border and round corners on a coloured background. In it stands
  a list with a border of its own, and in that a field with another. The top bar has four boxes, a name and a permission.
- **The Wiki's outline is a box at the start of the page.** It is gone after the first turn of the wheel, does not say what is
  being read, and leaves the smaller headings out. *Commands and Triggers* has 15 large and 10 small ones.
- **The creator of animations** has all it needs, in too little room:
  - the time is as wide as the screen above it, its blocks are pale, and what can be pulled does not show it;
  - the page *Text* also holds the place, who sees it, how often it plays and what follows, so it has to be scrolled, and what
    holds for one text stands among what holds for the whole animation;
  - 79 examples stand in two narrow columns without a search;
  - the list of frames, the text of a frame and its time stand below each other, and the last of them is out of sight.

## 2. Decisions (the owner, 2026-12-28)

1. **One surface on every page**, not only on Commands and Triggers.
2. **The top bar is icons and the clock's digits.** The name and the permission are in the account panel.
3. **The Wiki gets an outline**, no bookmarks of one's own.
4. **All four parts** of the creator are done again.
5. **It is plain which text is edited** (after a look at the mockup). The settings begin with the texts of the animation, each
   with its place and its words, and the chosen one is filled; the same line is filled in the time; the text itself is framed
   on the screen. *Shown as* is a list, since a row of places looked like the choice of the text.
6. **The language is its letters** (EN, VI), not a globe, and its list is as wide as its words. **The clock is one cell**: its
   sign, the time and the plus stand together, and a press anywhere in it adds time.
7. **It looks like VelocityConduit** (after a look at the mockup). One plain surface could be any tool's, so the line of the
   logo runs through it: thin, bent at 45°, with rings where it ends or passes a part, from cyan into green. It is one
   circuit, with a source and with ends:
   - **its source is the session's clock.** It goes up and around the clock and runs under the top bar to both sides. The
     other tools stand over it without a mark; under one that is open it is thicker. A branch to every tool and a frame of its
     own for the clock were tried and looked restless;
   - **to the left it carries the name**: the logo without its ground, whose V stands on it with its lower ring, and letters
     drawn for it, whose *y* goes down to it. From there it goes down the menu to the open page, into the list to the open
     file and definition, and under an open search to the cross that closes it;
   - **to the right it feeds what is edited**: from the ring of the account down through the switch of the definition, around
     *Form* or *YAML*, whichever is chosen, and under the tabs to the open one. It goes on to a small ring where that row begins,
     and there turns down through the parts of the definition and its actions, because those run one after the other, or along
     its YAML. While the definition is off, the current ends at its switch, and all behind that is unlit. The switch is a stop
     of the line, a rectangle with round corners;
   - **what it goes around, it lights**: the clock and the chosen view have a ground in the colour of the line. It begins right at
     that, on every side that is closed, and fades to nothing at the one that is open. It changes colour when the line around it
     does;
   - **it leads to what is open and through what runs, and nowhere else. A page is one place.** The Overview, Configs, Recent
     runs and About have no line of their own, and neither a tab nor an entry of the menu that is not open has a
     ring. A build with rings on every page was tried by the owner the same day and taken back: with that many, none of them
     says anything. A dry run and the chain map show the order in which something runs, so they look the same;
   - grey is what is only there: the branches to what is not open, and the line under the tabs before the open one. It is as
     thick as the rest. As a border of one pixel it was hardly seen, and looked like a gap;
   - on a phone there is no menu at the side and no list beside the page. The rest is as on a large screen;
   - outside the pages (dialogs, the floating Wiki) nothing is drawn that would lead nowhere;
   - on the Wiki it runs down the edge of the list to the page that is open, and the search is a branch of it: that list is a menu
     as well. The public Wiki has no session and no clock, so there **its source is the name**, and it leaves the foot of the V.
     On a phone, where that list is folded, the name stands alone;
   - **the way to the other view is a switch too.** As the line goes over to *Form* or *YAML*, what is behind it runs out, and a new
     current comes out of the chosen one, through the tab and down what it shows.

   **No gap, no step, no pixel too many.** The first build joined the line from borders, masks and clipped boxes of the style.
   On a display at 125 or 150 % the browser rounds each of those in its own way, and the owner saw slits and crooked bends.
   Now each part of the page has one drawing that is measured and drawn in pixels of the screen, again when that scale
   changes; its strokes stand in the middle of whole pixels, and two drawings that meet share their last one.

   The way through a definition is measured from what is there, so it follows folding, long words and every width. In the list
   only the rows that change are touched.
8. **The line follows the session's clock, in three sets of colours**, each going over from one into the next as the logo does:
   cyan to green; yellow to orange with two minutes left; coral to crimson with half a minute left. With time added it is
   itself again. Each time the new colour leaves the clock like a current: along the top bar both ways, down every branch in
   the order it gets there and to every end, in at most three seconds; the name lights up as it passes. Besides that the line
   runs out to a search that is opened and back. Its ring slides to the tab or the page that is chosen, whichever way that lies,
   and when it is at its tab the light goes on through the parts or the YAML that this one holds. In the list the light goes to
   what is opened along the branches: out of the row that was open, back to the file or folder that holds both, and into the new
   one. Turned on, a definition gets its current from the switch: it runs around the view and under the tabs to the last ring.
   Turned off, what is on the way runs out at the end. And **each press of the plus beside the clock sends a light** out of it to
   every end of what is lit, one after the other for who presses quickly. After signing in the page grows along it (9), and
   nothing else about it moves. A press or scrolling the list ends a new colour at once, whoever asks for less motion gets all of
   it without the way, and the words, buttons and fields keep their colours.
9. **After signing in the page grows out of the name**, and a part of it is there when its branch has come to it (the owner's
   idea). While the link is checked only the name is seen, and light runs through its mark. Then the line leaves the foot of
   the V, goes along the top bar and around the clock to the account, and down every branch: to the entries of the menu, the
   rows of the list, the parts of the page. Where the page has no line of its own a branch grows for that moment, with a twig
   to each entry, and goes again when all is there.
   - **Nobody waits for it.** Everything is asked for as early as without it, all of it takes two and a half seconds
     unless `config.yaml` says otherwise (one second was so quick that it was hardly seen), and a press, a key, the wheel or another size of the window ends it. A part whose answer takes longer grows when it is there; 0.7 seconds
     after the line got to it, what says that it is loading is shown.
   - **From where the page was.** Who signs in again in the middle of a long page is back at that place, and what is seen
     there grows from the bar above it. Nothing waits for the line to come down past what lies above the window.
   - **Only after signing in**, with a link or a code. A page that is loaded again is there at once, and so is every page for
     who asks for less motion.

10. **How it looks is for the owner of the server to say** (`editor.look` in `config.yaml`, and the Configs tab): the colours of the
    line while the time is ample, in the last two minutes and in the last half minute; how long the page takes to grow; whether
    anything moves, and whether what goes from one place to another slides there.
    - **A colour is one or two, or `auto`.** On each theme it is made darker or lighter until it stands out from the page 3 to 1,
      and the figures of the clock 4.5 to 1. The light that runs along the line is made from it too. Buttons and links keep theirs:
      they are not a part of the line.
    - **Nothing here can break anything.** What cannot be read is reported, and Weditor's own is used. A colour without quotes is
      nothing at all for YAML, so that has a message of its own.
    - **Known before the first picture.** The plugin writes it on the page (`WebLook.dress`), so no other colour flashes up, and it
      comes through the relay as the rest of the page does. After *Confirm & apply* the open page has it at once.
    - Without animations, what Weditor shows of the game still moves: there the motion is what is looked at.

## 3. One surface

- The navigation, the list and the page share one background. A thin line separates them, and nothing else does.
- A part of a page is a heading that folds, with a thin line above it. The actions of a list are rows with a line between them.
- The four numbers of the Overview are one row.
- **What keeps its border:** what is typed into, dialogs, menus, the place where files are dropped, and code. A warning keeps
  its colour and its icon.

**The top bar**

- Each tool is a flat cell as high as the bar. A line under it marks what is open or switched on.
- The language is its letters, EN or VI. The list behind it is the same one, for the keyboard and for screen readers too.
- The clock keeps its digits, since the time left has to be seen before it is over, and its colours when little is left.
- The account is a round avatar with a dot: green for who may edit, grey for who may only look. Its label says it in words.
- A phone has one row instead of two.

## 4. On this page

- A column beside the article that stays while the page scrolls. A line runs along it and bends in for smaller headings; a
  bright stretch marks what is on the screen, and a ring what is being read.
- Numbers stand only where the headings are steps. In the page's text they are written as `## 1. Sign in`. The number is not
  part of the address, so links to that heading go on working.
- Where there is no room for a column (a phone, the floating Wiki) it is one line at the top that names the heading being read
  and opens the outline.
- Weditor, the floating Wiki and the public Wiki have the same one, because they share `js/wiki.js`.

## 5. The creator of animations

| | Now | M42 |
|---|---|---|
| The screen | shrinks when a text is added | the game's own size, 854 × 480, on a laptop of 1280 × 640 |
| The time | under the screen | across the whole window, with seconds, three tints for the three parts, handles that show, and a zoom |
| The settings | five pages, one of them long | only what belongs to the chosen text; what holds for all of it is one button in the head |
| The examples | two narrow columns | a gallery beside the screen, with a search and the groups one press away |
| Frames | a list of seven rows | a list as high as the window, the text and the time always below it, several frames at once, and the frame before as a shadow |

What draws and what writes stays: `animation.js`, `game-screen.js`, `game-deck.js`, and in `animation-maker.js` the parts that
turn the settings into YAML. Opening an animation and saving it again must not change a letter of it.

## 6. Not in it

Keeping one's own look for the next animation, a boss bar that stays, animations in the tab list, bookmarks in the Wiki.

## 7. How it will be checked

| | |
|---|---|
| One surface | no part of a page has a closed border, in both themes; the text keeps its contrast on the new background |
| The top bar | one row at 390 and 320 px; every cell has a name and works from the keyboard; nothing moves when the clock changes |
| The outline | what is marked is what is read, the last heading too; a press leads there; also in the floating and the public Wiki |
| The creator | all 79 examples go in and come out as they were; pulling a block while zoomed in gives the right time; several frames, and undo |
| Everywhere | 1280 px at 150 %, 1920, 390 and 320 px, English and Vietnamese, light and dark, letters as wide as those of Linux |
| The line | on every page and tab, at 1920, 1280, 1000, 820, 640, 390 and 320 px and on a phone held sideways, for an editor and a viewer, with wide letters, and with the bars that say something over the page: from the clock one gets to every piece of it; no ring over words, no line across a button; none on a page that is one place; drawing it again is quick, and choosing another one of 2,000 definitions too |
| What is pressed | on all of these, nothing of it lies under something else |
| Its pixels | in a browser that really runs at 100, 125, 150, 175, 200, 262.5 and 300 %: the picture of the page is compared with what was drawn, pixel by pixel. None is missing, stray, covered or of a wrong colour, every bend is the same on both sides, and all that is lit hangs together. From the clock and from the chosen one of *Form* and *YAML* out to the line around them, on every row and every column, there is no pixel without its ground, and towards the open side that gets weaker from pixel to pixel, down to nothing |
| The public Wiki | built, and served with its own headers, at 100 to 300 %: the line goes from the name to the open page and to the search, compared pixel by pixel as above, and on a phone there is none; another page opens at its heading, and the list stands still to the end of it |
| The ring of the account | in one place on every page and every tab, and in every frame while one changes into another, with a scrollbar that comes and goes too |
| After signing in | on 17 pages from a phone to 1920 px, six of them scrolled down, in a browser that really runs at 100 to 300 %: each piece of the line begins where another has come to, and not before; nothing is seen before the line is there; at the end nothing of it is left and the page is the same as without it. It asks the plugin for the same as without it, a press, a key, the wheel and another size end it, and with 2,000 definitions it takes less than drawing their list |
| Another tab | the ring slides there from either side, by a press and by the keyboard, also when a scrollbar comes or goes with the tab, and the light goes on only when it is there; at once with reduced motion |
| Another row of the list | the light goes there along the branches: up and down, into another file, from a link, out of a row that is out of sight, while the list is built again, and to a third row that is opened on the way. In every frame every branch is there. Where only the list has changed, it is there at once |
| Scrolled on the way | the page is scrolled while the switch, a view, a tab, a search or the files of Backups slide: in the end all of it stands as when it is drawn anew |
| The switch | turned on and off, by a press too, the current runs from it to the last ring, place by place and past the rings in their order; also while the page is drawn anew, and one after the other when it is turned quickly. Held at five places of its way, at 125, 150 and 200 %, no pixel of the line is missing, stray or of the other kind |
| The other view | chosen, and chosen to and fro: what was lit runs out, and the new current runs from the chosen view to the end, place by place; with a definition that is off, and with reduced motion, nothing runs |
| How it looks | very pale, very dark and strong colours of one's own on both themes: all are seen, and the line has them in each state; the page grows about as long as it is told, and not at all for 0; without sliding the line is there at once, without animations nothing moves. The plugin and the page read a value in the same way, a wrong one is refused in the tab and reported from the file, and a `config.yaml` of 1.12.1 gets the new part with its comments |
| The plus | pressed eight times, 0.12 seconds apart: eight lights, each comes to every ring that is lit and leaves nothing behind, another tab that is opened meanwhile does not cut them off, the plugin is asked no more than five times, and there is one message, which does not lie over the plus |
| Waiting | with answers that take 0.6 seconds nothing of the line is drawn outside of what holds it |
| Messages | over each bar at the lower edge with its buttons, and at the top while a dialog is open: none of what ends a change is covered |
| Pulled about | with the bar beside the list pulled out and in many times, at 100, 125 and 150 %, the line stands where it does on a page that has just been opened, and every ring is round |
| The clock's colour | reaches every part of the line on every page, covers the same pixels on its way as at rest, leaves nothing behind, no frame over 50 ms, and is there at once with reduced motion |
| Many players | not slower than 1.12.1 with 1,000 players online and 100 triggers |

The places and the pixels are exact. What moves is looked at from picture to picture, and how many of them there are depends on
the computer: there it is enough when nine of ten are right, and it is looked at up to three times. Of the checks that say how
long something takes, one in ten may be late (`tools/check/timed.cjs`).

## 8. What was built

- **The line** is six scripts: `js/wire-sheet.js` draws in pixels of the screen, `js/brand.js` draws the logo and the letters,
  `js/shell-wire.js` knows where the line goes, `js/current.js` lets the clock's colour run through it, `js/surge.js` the lights
  of the plus and the current of a switch, and `js/grow.js` lets the page grow along it after signing in. The public Wiki takes
  the first two and some functions of the third (`wiki-site/build.mjs`), among them the one that draws the line of the Wiki.
- **What opens and closes** goes through `js/slide.js` (since 1.16.3): the page has the new state at once, and only its height
  takes a moment to follow. The line is told where such a part ends for now (`slideFloor`).
- **Its look** is `js/look.js`, which makes the colours of both themes and says whether anything moves, `js/look-fields.js`, the fields
  of the Configs tab, and `web/WebLook.java`, which reads `editor.look`.
- **The outline** is one function in `js/wiki.js`, for articles and for the reference pages.
- **The creator** was one script and is five: `animation-maker.js` (the window, undo, what is kept), `animation-time.js`,
  `animation-gallery.js`, `animation-frames.js` and `animation-fields.js`. They share the object `m`.
- **The stylesheet** was one file of 4,300 lines with later rules over earlier ones. It is 21 files in `web/css`, one for each
  part of the page, and `web/style.css` only lists them. The plugin still sends one: `StyleSheet.java` puts the files in place
  of their `@import` lines when it is first asked, and the mock server, the public Wiki's build and the checks do the same with
  `tools/check/web-style.cjs`. 339 declarations that a later rule replaced are gone.
- **The checks:** `web-line-acceptance.cjs` is new, for one surface, the top bar, the line, the clock's colour, the page after
  signing in and the outline; `line-pixels.cjs` does its comparison of pixels, and that of the public Wiki's line in
  `wiki-site-acceptance.cjs`.
  `web-animation-acceptance.cjs` has the gallery, the zoom, several frames and all examples. The others were changed only where
  the design is another.

Found by the checks on the way, and put right: a chain of 40 triggers left 48 px for its words at 320 px; *Show me* had no name for a
screen reader where it is only an icon; a table of the Wiki scrolled sideways at 1280 px; a definition opened from another
page could stay under the foot of the list, since 1.11.1; and while the page loaded, English words and the footer stood there
for a moment before the scripts ran.

The comparison with 1.12.1 on a busy server showed a fault that was there before: after every answer of the plugin the page
wrote its bar heights on the root again, though they were the same, and the browser went through the whole list each time.
They are written when they change now, and opening a trigger takes 35 ms of work instead of 166. The other steps take about as
long as before, up to 15 ms more. The new pictures of the README showed the review's panel over the line under the top bar; it
begins below it now.

**Other browsers.** The suites drive Chromium. Before the release nearly all of them were also run once in the engines of Safari
and Firefox, and 1.12.1 beside them. What they found was put right, and where it can be the suites ask for it in Chromium now:

- Safari goes through a drawing in its order. What clips the line under the top bar stood after it, and after signing in that
  line was not there. It stands before it now.
- Safari and a phone lay a page out in its own pixels, Chrome in those of the screen. A drawing that is not a whole number of
  both is made a little smaller, and the line in it gets soft. Its size is one that is whole in both.
- Between 701 and 820 px, an iPad held upright, the files of Backups lay over what is below them.
- The offer to bring back what was typed before a page was loaded again stood over the tabs, where the line comes down and,
  on a narrow page, *Form* and *YAML* stand. It is under the tabs now, beside the line.
- Without a connection, a phone's top bar lay over the way back. That was so before M42.

**A session that ends in the middle of a page.** After signing in again the line first went all the way down from the top of
that page, and what was seen of it came up to three seconds later. It begins at the bar above what is seen now. At the very end
of a page the place itself came back only after two seconds, before M42 too: on a scaled display it lies between two pixels, and
the page was taken for too short. A page whose content was more than two seconds late over a slow connection stayed at its top.
It goes to its place now when the content is there, unless something was scrolled or pressed meanwhile.

**The very end of a page.** There a browser pushes the columns that stay in view up by a part of a pixel on a scaled display,
because the page ends between two pixels. The line was drawn for one place and shown at another: at 150 % the way into the list
lost its colour and hung one pixel off. The columns reach one pixel further down now, where nothing is seen of it, and are no
longer pushed. The suite scrolls to the end of pages at seven scales and asks where the columns stand.

**What the owner saw in use.** None of this had been looked for by a suite:

- With the bar beside the list pulled out and in many times, the rings of the parts became long. A drawing is moved by less
  than a pixel, to begin on a whole one, and each time its holder had moved by a part of one that was added to the last: at
  150 % it was 57 px away in the end. It stays within one pixel of its place now, whatever is pulled, scrolled or zoomed. One
  whose holder lay half way between two pixels still went over to the other one each time it was drawn; it keeps the one it has.
- The ring slid to some tabs and jumped to others. The way it ran on ended at the new tab, so one that lay further right was
  reached at once, and a scrollbar that came or went with the tab cut the run short in the other direction. Now it goes along
  the whole row, and a page that is drawn again on the way leaves it alone.
- In the list another row was simply lit. The owner wanted the light to slide there as well, and now it does. On the way to
  that, one more was found: with a search open, its ring stood 2 px beside the cross after another page was opened.
- *Show me*, the switch and *Form | YAML* were a box, a pill and a box in two halves, three shapes that nothing else on the
  page had any more. The tools of a page are flat now, like those over the list. The switch is a rectangle on the line. The line
  goes around the view that is chosen, as it goes around the clock, and slides over to the other one; where the page is narrow
  the two stand beside the name of the file, and it goes around from the side. That view has a ground, drawn from the points of
  the line itself, so nothing can show between the two. At first it was one flat colour that broke off where the line is open.
  The owner asked for it to fade there, and for the clock to have it too.
- While a new colour ran along the line and the definition was off, the end of the line showed inside of its switch, and in the
  ring of a part with a problem it showed too. What keeps its own colour is drawn over the line in that moment as well now.
- The ring of the account stood a few pixels beside its place while a definition was open: the line came down where the
  switch is, and the ring went with it. The account alone says where its ring is now, and the line goes over from there.

After using the build that had all of this, the owner asked for four more things:

- Under the tabs before the open one the grey line only stopped, and looked broken off. It goes to a small ring now, in one
  place on every tab, and what a tab holds hangs from that ring.
- Turning a command or trigger on or off changed all of the line at once. The current runs from the switch now.
- While a list was loading, grey lines stood around *Overview*. The bars that say so had taken the list's drawing out of the
  page, and its place was then measured as the corner of the window. The drawing stays where it is while the rows change.
- A light for each press of the plus. The button was locked until the plugin had answered, so of quick presses most were lost;
  it takes every one now, and one request goes at a time. The first message came over the plus and took the second press, and
  after some presses the messages lay over the switch, too. **Messages come at the lower right now**, above each bar with
  buttons. And these requests count together with those that save: whoever had played with the plus could not have saved for a
  minute. When the hour is full, nothing is asked for twenty seconds.

What runs along the line is kept as how far each light has got, not as what of it has been drawn. So another tab, a fold or an
answer of the plugin may draw the page anew in the middle of it. At first nothing was kept but the drawing, and the lights ended
wherever something else changed.

Pressing here and there at random, with a look at the line each time it is at rest, found three more:

- Scrolled within the fifth of a second in which the switch slides, the page showed it as far beside its place as it had been
  scrolled, and there it stayed. The place had been measured on the screen before that. What a slide goes on with is measured
  on its own drawing now, which moves with the page, and the same was put right under the files of Backups and the Wiki's search.
- When the search of the files closed, the ring stood up to 10 px beside the word it belongs to: that word was still coming back,
  small and further to the left, when its place was taken.
- On a narrow page the line around *YAML* ran 2 px over the last tab. The two views stand a little higher there now.

The browser of the suites hides the scrollbar that a window on Windows shows, so the owner sees another width than they did.
Some of them show it now, at the owner's own size too. All that came of it: while the page grows after signing in it gets its
scrollbar, the account keeps its place in the end, and the branch below it began some 8 ms before the line was there.
