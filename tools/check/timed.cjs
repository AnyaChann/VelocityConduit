"use strict";

// Two rules for what depends on how fast the computer is (used by web-line-acceptance.cjs and real-proxy-acceptance.cjs).
//
// How long something takes, soon(): it is enough when nine of ten such checks of a run are in time. One that is not is told as
// LATE, so it stays in sight. What is seen while something moves, glimpse(): it is enough when nine of ten pictures are right,
// most(), and when they are not, the job is done again. What is wrong three times in a row is wrong on any computer.
//
// What is drawn, said or written at rest does not depend on the computer. That is checked as ever, and to the pixel where it was
// asked for.

var AsyncLocalStorage = require("async_hooks").AsyncLocalStorage;
var TRIES = 3;

function enough(right, all) { return right * 10 >= all * 9; }

// Of many pictures or measurements: are nine of ten right?
exports.most = function (all, right) { return all.length > 0 && enough(all.filter(right).length, all.length); };

// soons(tell) gives soon(ok, name, extra); its end(check) says whether enough of them were in time
exports.soons = function (tell) {
  var seen = [];
  function soon(ok, name, extra) {
    seen.push(!!ok);
    tell((ok ? "PASS " : "LATE ") + name, ok ? undefined : extra);
  }
  soon.end = function (check) {
    var right = seen.filter(Boolean).length;
    if (seen.length) check(enough(right, seen.length), "in time: " + right + " of the " + seen.length + " that say how long something takes; nine of ten are enough");
  };
  return soon;
};

// glimpses(tell, check) gives glimpse(ok, name, extra), for what runs within its job(run). Several jobs may run side by side
exports.glimpses = function (tell, check) {
  var jobs = new AsyncLocalStorage();
  function glimpse(ok, name, extra) {
    var job = jobs.getStore();
    if (ok || !job || job.tries === TRIES) return check(ok, name, extra);
    job.again = true;
    tell("AGAIN " + name, extra);
  }
  glimpse.job = async function (run) {
    for (var job = { tries: 0, again: true }; job.again;) { job.again = false; job.tries++; await jobs.run(job, run); }
  };
  return glimpse;
};
