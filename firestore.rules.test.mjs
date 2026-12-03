// Firestore security-rules tests.
//
//   npm run test:rules
//
// runs them against the Firestore emulator (the same command runs in CI, see
// .github/workflows/rules.yml). Each case seeds a small fixture, performs one
// request as a signed-in user (or anonymously) and asserts whether the rules
// allow it. Cases named "HOLE: …" are attacks the previous rules allowed.
import { readFileSync } from 'node:fs';
import { after, before, test } from 'node:test';
import {
  assertFails,
  assertSucceeds,
  initializeTestEnvironment,
} from '@firebase/rules-unit-testing';
import { collection, deleteDoc, doc, getDoc, getDocs, setDoc } from 'firebase/firestore';

// Fixture: two couples (alice + bob, and dave who is still waiting), plus
// mallory, carol and an anonymous visitor who are not part of any couple.
const SEED = {
  "users/alice": {"displayName":"Alice","photoUrl":"https://x/a","coupleId":"couple1","lastActiveAt":1},
  "users/bob": {"displayName":"Bob","photoUrl":"","coupleId":"couple1"},
  "users/carol": {"displayName":"Carol"},
  "users/dave": {"displayName":"Dave","coupleId":"forming1","legacyField":"x"},
  "users/mallory": {"displayName":"Mallory"},
  "couples/couple1": {"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1},
  "couples/forming1": {"members":["dave"],"inviteCode":"XYZ789","createdAt":1},
  "invites/ABC234": {"coupleId":"couple1","createdBy":"alice"},
  "invites/XYZ789": {"coupleId":"forming1","createdBy":"dave"},
  "couples/couple1/messages/m1": {"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}},
  "couples/couple1/messages/m2": {"senderUid":"alice","type":"photo","body":"b64","once":true,"sentAt":1},
  "couples/couple1/messages/m3": {"type":"text","body":"legacy","sentAt":1},
  "couples/couple1/daily/2026-12-03": {"answers":{"alice":"mine"}},
  "couples/couple1/quiz/2026-12-03": {"alice":{"answer":1,"guess":2}},
  "couples/couple1/state/shared": {"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"},
  "couples/couple1/roulette/state": {"usedIndices":[1,2],"answers":{"alice":{"questionIndex":1,"answer":"x"}}},
  "couples/couple1/pings/p1": {"senderUid":"bob","type":"HEART","sentAt":1,"opened":false},
  "couples/couple1/stories/s1": {"senderUid":"bob","photo":"x","caption":"","createdAt":1,"expiresAt":2,"reactions":{}},
  "couples/couple1/timeCapsules/t1": {"senderUid":"bob","title":"x","message":"y","unlockAt":1,"createdAt":1,"opened":false},
  "couples/couple1/voiceLetters/v1": {"senderUid":"bob","audioBase64":"x","durationSec":1,"caption":"","createdAt":1},
  "couples/couple1/todos/td1": {"title":"Dinner","done":false,"createdBy":"bob","createdAt":1},
  "couples/couple1/memories/mem1": {"title":"Trip","photo":null,"dateMillis":1,"createdBy":"bob","createdAt":1},
  "couples/couple1/events/e1": {"title":"Anniv","dateMillis":1,"createdBy":"bob","createdAt":1},
  "couples/couple1/soundtrack/so1": {"uri":"x","source":"manual","title":"Song","artist":"A","sharedBy":"bob","sharedAt":1,"reaction":null},
  "couples/couple1/rituals/r1": {"name":"Walk","createdBy":"alice","createdAt":1,"active":true,"streak":0,"longestStreak":0,"lastCompletedAt":null},
  "couples/couple1/rituals/r1/logs/l1": {"completedBy":"alice","completedAt":1,"note":null},
  "couples/couple1/call/current": {"status":"ended","caller":"bob","video":false,"offerSdp":"v=0","answerSdp":null,"startedAt":1},
  "couples/couple1/call/current/callerCandidates/c1": {"candidate":"x","sdpMid":"0","sdpMLineIndex":0},
  "couples/couple1/notes/n1": {"senderUid":"bob","text":"hi","style":"yellow","sentAt":1},
};

// [name, request, allowed]
//   request.uid     null for an anonymous visitor
//   request.method  get | list | create | update | delete
//   request.path    document path, or collection path for list
//   request.next    the document a create/update writes
//   request.existing  replaces the seeded document at path
//   request.patch   extra fixture documents for this case only
const CASES = [
  // ── authentication ────────────────────────────────────────────────────────
  ["anonymous cannot read a profile", {"uid":null,"method":"get","path":"users/alice"}, false],
  ["anonymous cannot read a couple", {"uid":null,"method":"get","path":"couples/couple1"}, false],
  ["anonymous cannot read messages", {"uid":null,"method":"get","path":"couples/couple1/messages/m1"}, false],
  ["anonymous cannot read an invite", {"uid":null,"method":"get","path":"invites/XYZ789"}, false],
  ["anonymous cannot write", {"uid":null,"method":"create","path":"couples/couple1/messages/m9","next":{"senderUid":"alice"}}, false],
  // ── couple membership ─────────────────────────────────────────────────────
  ["member reads the couple doc", {"uid":"alice","method":"get","path":"couples/couple1"}, true],
  ["member reads messages", {"uid":"bob","method":"get","path":"couples/couple1/messages/m1"}, true],
  ["member lists messages", {"uid":"bob","method":"list","path":"couples/couple1/messages"}, true],
  ["member lists pings", {"uid":"alice","method":"list","path":"couples/couple1/pings"}, true],
  ["member reads nested ritual logs", {"uid":"bob","method":"get","path":"couples/couple1/rituals/r1/logs/l1"}, true],
  ["outsider cannot list a forming couple subcollection", {"uid":"carol","method":"list","path":"couples/forming1/messages"}, false],
  ["nothing three levels below a couple is reachable", {"uid":"alice","method":"get","path":"couples/couple1/rituals/r1/logs/l1/deep/x","existing":{"completedBy":"alice"}}, false],
  ["cannot create a doc three levels below a couple", {"uid":"alice","method":"create","path":"couples/couple1/rituals/r1/logs/l1/deep/x","next":{"completedBy":"alice"}}, false],
  ["member reads call candidates", {"uid":"bob","method":"get","path":"couples/couple1/call/current/callerCandidates/c1"}, true],
  ["outsider cannot read a full couple", {"uid":"mallory","method":"get","path":"couples/couple1"}, false],
  ["outsider cannot read messages", {"uid":"mallory","method":"get","path":"couples/couple1/messages/m1"}, false],
  ["outsider cannot list messages", {"uid":"mallory","method":"list","path":"couples/couple1/messages"}, false],
  ["outsider cannot read nested logs", {"uid":"mallory","method":"get","path":"couples/couple1/rituals/r1/logs/l1"}, false],
  ["outsider cannot read call candidates", {"uid":"mallory","method":"get","path":"couples/couple1/call/current/callerCandidates/c1"}, false],
  ["outsider cannot write messages", {"uid":"mallory","method":"create","path":"couples/couple1/messages/m9","next":{"senderUid":"mallory","body":"x"}}, false],
  ["outsider cannot delete the couple", {"uid":"mallory","method":"delete","path":"couples/couple1","existing":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1}}, false],
  ["outsider may read a forming couple (join flow)", {"uid":"carol","method":"get","path":"couples/forming1"}, true],
  ["outsider cannot read a forming couple subcollection", {"uid":"carol","method":"get","path":"couples/forming1/messages/x"}, false],
  ["nobody can list couples", {"uid":"alice","method":"list","path":"couples"}, false],
  ["nobody can list users", {"uid":"alice","method":"list","path":"users"}, false],
  ["nobody can list invites", {"uid":"mallory","method":"list","path":"invites"}, false],
  ["create couple with only yourself", {"uid":"carol","method":"create","path":"couples/new1","next":{"members":["carol"],"inviteCode":"NEW123","createdAt":1}}, true],
  ["cannot create a couple with someone else in it", {"uid":"carol","method":"create","path":"couples/new2","next":{"members":["carol","bob"]}}, false],
  ["cannot create a couple for someone else", {"uid":"carol","method":"create","path":"couples/new3","next":{"members":["bob"]}}, false],
  ["cannot create a couple with no members", {"uid":"carol","method":"create","path":"couples/new4","next":{"inviteCode":"NEW124"}}, false],
  ["regression: outsider cannot inject a doc into a foreign couple", {"uid":"mallory","method":"create","path":"couples/couple1/messages/m99","next":{"members":["mallory"],"body":"injected","senderUid":"","sentAt":1}}, false],
  ["regression: outsider cannot inject a doc into a forming couple", {"uid":"mallory","method":"create","path":"couples/forming1/notes/n99","next":{"members":["mallory"],"text":"x"}}, false],
  ["regression: outsider cannot read a foreign subcollection doc that has a members list", {"uid":"mallory","method":"get","path":"couples/couple1/messages/m98","existing":{"members":["mallory"],"body":"x"}}, false],
  ["regression: anyone cannot read a forming couple subcollection doc", {"uid":"carol","method":"get","path":"couples/forming1/messages/m98","existing":{"members":["dave"],"body":"x"}}, false],
  ["regression: outsider cannot update a foreign subcollection doc", {"uid":"mallory","method":"update","path":"couples/couple1/messages/m98","next":{"members":["mallory"],"body":"y"},"existing":{"members":["mallory"],"body":"x"}}, false],
  ["regression: outsider cannot delete a foreign subcollection doc", {"uid":"mallory","method":"delete","path":"couples/couple1/messages/m98","existing":{"members":["mallory"],"body":"x"}}, false],
  // ── the membership hole ───────────────────────────────────────────────────
  ["member may edit a non-member field", {"uid":"bob","method":"update","path":"couples/couple1","next":{"members":["alice","bob"],"inviteCode":"NEW999","createdAt":1},"existing":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1}}, true],
  ["member may edit another non-member field", {"uid":"alice","method":"update","path":"couples/couple1","next":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1,"dissolving":true},"existing":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1}}, true],
  ["HOLE: member cannot add a third member", {"uid":"bob","method":"update","path":"couples/couple1","next":{"members":["alice","bob","mallory"],"inviteCode":"ABC234","createdAt":1},"existing":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1}}, false],
  ["HOLE: member cannot kick the partner", {"uid":"bob","method":"update","path":"couples/couple1","next":{"members":["bob"],"inviteCode":"ABC234","createdAt":1},"existing":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1}}, false],
  ["HOLE: member cannot hand the couple to someone else", {"uid":"bob","method":"update","path":"couples/couple1","next":{"members":["mallory"],"inviteCode":"ABC234","createdAt":1},"existing":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1}}, false],
  ["HOLE: member cannot swap themselves out", {"uid":"bob","method":"update","path":"couples/couple1","next":{"members":["alice","mallory"],"inviteCode":"ABC234","createdAt":1},"existing":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1}}, false],
  ["member may delete the couple (account deletion)", {"uid":"bob","method":"delete","path":"couples/couple1","existing":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1}}, true],
  // ── joining ───────────────────────────────────────────────────────────────
  ["joiner appends themselves to a forming couple", {"uid":"carol","method":"update","path":"couples/forming1","next":{"members":["dave","carol"],"inviteCode":"XYZ789","createdAt":1},"existing":{"members":["dave"],"inviteCode":"XYZ789","createdAt":1}}, true],
  ["cannot join a full couple", {"uid":"carol","method":"update","path":"couples/couple1","next":{"members":["alice","bob","carol"],"inviteCode":"ABC234","createdAt":1},"existing":{"members":["alice","bob"],"inviteCode":"ABC234","createdAt":1}}, false],
  ["cannot install someone else as the second member", {"uid":"carol","method":"update","path":"couples/forming1","next":{"members":["dave","mallory"],"inviteCode":"XYZ789","createdAt":1},"existing":{"members":["dave"],"inviteCode":"XYZ789","createdAt":1}}, false],
  ["cannot join by replacing the first member", {"uid":"carol","method":"update","path":"couples/forming1","next":{"members":["carol","dave"],"inviteCode":"XYZ789","createdAt":1},"existing":{"members":["dave"],"inviteCode":"XYZ789","createdAt":1}}, false],
  ["cannot join a couple that already has two members", {"uid":"carol","method":"update","path":"couples/forming1","next":{"members":["dave","bob","carol"]},"existing":{"members":["dave","bob"]}}, false],
  ["cannot join your own forming couple twice", {"uid":"dave","method":"update","path":"couples/forming1","next":{"members":["dave","dave"],"inviteCode":"XYZ789","createdAt":1},"existing":{"members":["dave"],"inviteCode":"XYZ789","createdAt":1}}, false],
  // ── messages: impersonation ───────────────────────────────────────────────
  ["send a text as yourself", {"uid":"bob","method":"create","path":"couples/couple1/messages/m9","next":{"senderUid":"bob","type":"text","body":"hey","replyToId":null,"replyText":null,"replySender":null,"sentAt":1}}, true],
  ["send a view-once photo as yourself", {"uid":"bob","method":"create","path":"couples/couple1/messages/m9","next":{"senderUid":"bob","type":"photo","body":"b64","once":true,"sentAt":1}}, true],
  ["send a voice note as yourself", {"uid":"bob","method":"create","path":"couples/couple1/messages/m9","next":{"senderUid":"bob","type":"voice","body":"a","durationSec":3,"sentAt":1}}, true],
  ["HOLE: post a message as the partner", {"uid":"bob","method":"create","path":"couples/couple1/messages/m9","next":{"senderUid":"alice","type":"text","body":"forged","sentAt":1}}, false],
  ["HOLE: post a photo as the partner", {"uid":"bob","method":"create","path":"couples/couple1/messages/m9","next":{"senderUid":"alice","type":"photo","body":"b64","sentAt":1}}, false],
  ["HOLE: post a message with no sender", {"uid":"bob","method":"create","path":"couples/couple1/messages/m9","next":{"type":"text","body":"anon","sentAt":1}}, false],
  ["HOLE: rewrite the sender of your own message", {"uid":"bob","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"alice","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, false],
  ["HOLE: rewrite the sender of the partner message", {"uid":"bob","method":"update","path":"couples/couple1/messages/m2","next":{"senderUid":"bob","type":"photo","body":"b64","once":true,"sentAt":1},"existing":{"senderUid":"alice","type":"photo","body":"b64","once":true,"sentAt":1}}, false],
  // ── messages: edits, receipts, reactions, view-once, deletes ───────────────
  ["sender edits own text", {"uid":"bob","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"edited","sentAt":1,"reactions":{"bob":"❤"},"editedAt":2},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["HOLE: partner edits my message", {"uid":"alice","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"hacked","sentAt":1,"reactions":{"bob":"❤"},"editedAt":2},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, false],
  ["HOLE: partner wipes my message body", {"uid":"alice","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"","sentAt":1,"reactions":{"bob":"❤"}},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, false],
  ["HOLE: sender swaps their photo for a different one", {"uid":"alice","method":"update","path":"couples/couple1/messages/m2","next":{"senderUid":"alice","type":"photo","body":"other","once":true,"sentAt":1},"existing":{"senderUid":"alice","type":"photo","body":"b64","once":true,"sentAt":1}}, false],
  ["HOLE: flip the view-once flag", {"uid":"bob","method":"update","path":"couples/couple1/messages/m2","next":{"senderUid":"alice","type":"photo","body":"b64","once":false,"sentAt":1},"existing":{"senderUid":"alice","type":"photo","body":"b64","once":true,"sentAt":1}}, false],
  ["recipient stamps a read receipt", {"uid":"alice","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"},"seenAt":2},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["sender stamps a read receipt on own message", {"uid":"bob","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"},"seenAt":2},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["add own reaction", {"uid":"alice","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤","alice":"😂"}},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["change own reaction", {"uid":"alice","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤","alice":"🔥"}},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["remove own reaction", {"uid":"alice","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["add reaction to a message with none", {"uid":"bob","method":"update","path":"couples/couple1/messages/m2","next":{"senderUid":"alice","type":"photo","body":"b64","once":true,"sentAt":1,"reactions":{"bob":"❤"}},"existing":{"senderUid":"alice","type":"photo","body":"b64","once":true,"sentAt":1}}, true],
  ["HOLE: forge the partner reaction", {"uid":"alice","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"😂"}},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, false],
  ["HOLE: wipe all reactions", {"uid":"alice","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{}},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, false],
  ["receipt and own reaction together", {"uid":"alice","method":"update","path":"couples/couple1/messages/m1","next":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤","alice":"😂"},"seenAt":2},"existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["burn a view-once photo (recipient)", {"uid":"bob","method":"update","path":"couples/couple1/messages/m2","next":{"senderUid":"alice","type":"photo","body":"","once":true,"sentAt":1},"existing":{"senderUid":"alice","type":"photo","body":"b64","once":true,"sentAt":1}}, true],
  ["burn a view-once photo (sender)", {"uid":"alice","method":"update","path":"couples/couple1/messages/m2","next":{"senderUid":"alice","type":"photo","body":"","once":true,"sentAt":1},"existing":{"senderUid":"alice","type":"photo","body":"b64","once":true,"sentAt":1}}, true],
  ["HOLE: burn a view-once photo and flip flags", {"uid":"bob","method":"update","path":"couples/couple1/messages/m2","next":{"senderUid":"alice","type":"photo","body":"","once":false,"sentAt":1},"existing":{"senderUid":"alice","type":"photo","body":"b64","once":true,"sentAt":1}}, false],
  ["sender deletes own message", {"uid":"bob","method":"delete","path":"couples/couple1/messages/m1","existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["partner may delete my message (a member can delete the couple anyway)", {"uid":"alice","method":"delete","path":"couples/couple1/messages/m1","existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["legacy message without sender can be deleted", {"uid":"alice","method":"delete","path":"couples/couple1/messages/m3","existing":{"type":"text","body":"legacy","sentAt":1}}, true],
  ["legacy message: read receipt still works", {"uid":"alice","method":"update","path":"couples/couple1/messages/m3","next":{"type":"text","body":"legacy","sentAt":1,"seenAt":2},"existing":{"type":"text","body":"legacy","sentAt":1}}, true],
  ["legacy message: nobody can rewrite the body", {"uid":"bob","method":"update","path":"couples/couple1/messages/m3","next":{"type":"text","body":"x","sentAt":1},"existing":{"type":"text","body":"legacy","sentAt":1}}, false],
  ["account deletion erases the partner messages", {"uid":"alice","method":"delete","path":"couples/couple1/messages/m1","existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, true],
  ["outsider cannot delete a message", {"uid":"mallory","method":"delete","path":"couples/couple1/messages/m1","existing":{"senderUid":"bob","type":"text","body":"hi","sentAt":1,"reactions":{"bob":"❤"}}}, false],
  // ── daily question / quiz ─────────────────────────────────────────────────
  ["add own daily answer (create)", {"uid":"bob","method":"create","path":"couples/couple1/daily/2026-12-04","next":{"answers":{"bob":"bob"}}}, true],
  ["add own daily answer (update)", {"uid":"bob","method":"update","path":"couples/couple1/daily/2026-12-03","next":{"answers":{"alice":"mine","bob":"bob"}},"existing":{"answers":{"alice":"mine"}}}, true],
  ["HOLE: forge the partner daily answer", {"uid":"bob","method":"update","path":"couples/couple1/daily/2026-12-03","next":{"answers":{"alice":"forged"}},"existing":{"answers":{"alice":"mine"}}}, false],
  ["HOLE: delete the partner daily answer", {"uid":"bob","method":"update","path":"couples/couple1/daily/2026-12-03","next":{"answers":{"bob":"bob"}},"existing":{"answers":{"alice":"mine"}}}, false],
  ["HOLE: create a daily doc with both answers", {"uid":"bob","method":"create","path":"couples/couple1/daily/2026-12-05","next":{"answers":{"alice":"x","bob":"bob"}}}, false],
  ["cannot smuggle extra fields into a daily doc", {"uid":"bob","method":"update","path":"couples/couple1/daily/2026-12-03","next":{"answers":{"alice":"mine","bob":"bob"},"extra":1},"existing":{"answers":{"alice":"mine"}}}, false],
  ["member reads daily answers", {"uid":"bob","method":"get","path":"couples/couple1/daily/2026-12-03"}, true],
  ["account deletion removes daily docs", {"uid":"bob","method":"delete","path":"couples/couple1/daily/2026-12-03","existing":{"answers":{"alice":"mine"}}}, true],
  ["submit own quiz entry (create)", {"uid":"bob","method":"create","path":"couples/couple1/quiz/2026-12-04","next":{"bob":{"answer":0,"guess":1}}}, true],
  ["submit own quiz entry (update)", {"uid":"bob","method":"update","path":"couples/couple1/quiz/2026-12-03","next":{"alice":{"answer":1,"guess":2},"bob":{"answer":0,"guess":1}},"existing":{"alice":{"answer":1,"guess":2}}}, true],
  ["HOLE: forge the partner quiz entry", {"uid":"bob","method":"update","path":"couples/couple1/quiz/2026-12-03","next":{"alice":{"answer":3,"guess":3}},"existing":{"alice":{"answer":1,"guess":2}}}, false],
  ["HOLE: create a quiz doc with both entries", {"uid":"bob","method":"create","path":"couples/couple1/quiz/2026-12-05","next":{"alice":{"answer":0,"guess":0},"bob":{"answer":0,"guess":1}}}, false],
  ["account deletion removes quiz docs", {"uid":"bob","method":"delete","path":"couples/couple1/quiz/2026-12-03","existing":{"alice":{"answer":1,"guess":2}}}, true],
  // ── shared state ──────────────────────────────────────────────────────────
  ["set own mood", {"uid":"bob","method":"update","path":"couples/couple1/state/shared","next":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null},"bob":{"emoji":"😴","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"},"existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"}}, true],
  ["HOLE: forge the partner mood", {"uid":"bob","method":"update","path":"couples/couple1/state/shared","next":{"moods":{"bob":{"emoji":"😴","dateKey":"2026-12-03"}},"typing":{"bob":1},"coupleColor":"Rose"},"existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"}}, false],
  ["HOLE: wipe the partner mood", {"uid":"bob","method":"update","path":"couples/couple1/state/shared","next":{"moods":{},"typing":{"bob":1},"coupleColor":"Rose"},"existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"}}, false],
  ["set own typing heartbeat", {"uid":"bob","method":"update","path":"couples/couple1/state/shared","next":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":2},"coupleColor":"Rose"},"existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"}}, true],
  ["HOLE: forge the partner typing heartbeat", {"uid":"bob","method":"update","path":"couples/couple1/state/shared","next":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"alice":2},"coupleColor":"Rose"},"existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"}}, false],
  ["set couple colour", {"uid":"alice","method":"update","path":"couples/couple1/state/shared","next":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Ocean"},"existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"}}, true],
  ["set anniversary", {"uid":"alice","method":"update","path":"couples/couple1/state/shared","next":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose","anniversaryMillis":1700000000000},"existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"}}, true],
  ["set countdown", {"uid":"bob","method":"update","path":"couples/couple1/state/shared","next":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose","countdown":{"title":"Trip","targetMillis":1,"createdBy":"bob"}},"existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"}}, true],
  ["clear countdown", {"uid":"bob","method":"update","path":"couples/couple1/state/shared","next":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"},"existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose","countdown":{"title":"Trip","targetMillis":1,"createdBy":"bob"}}}, true],
  ["create a state doc with only your own keys", {"uid":"bob","method":"create","path":"couples/couple1/state/other","next":{"typing":{"bob":1}}}, true],
  ["HOLE: create a state doc with the partner key", {"uid":"bob","method":"create","path":"couples/couple1/state/other","next":{"moods":{"alice":{"emoji":"❤"}}}}, false],
  ["account deletion removes state", {"uid":"bob","method":"delete","path":"couples/couple1/state/shared","existing":{"moods":{"alice":{"emoji":"❤","dateKey":"2026-12-03","statusWord":null}},"typing":{"bob":1},"coupleColor":"Rose"}}, true],
  // ── roulette ──────────────────────────────────────────────────────────────
  ["roulette: mark a question used", {"uid":"bob","method":"update","path":"couples/couple1/roulette/state","next":{"usedIndices":[1,2,3],"answers":{"alice":{"questionIndex":1,"answer":"x"}}},"existing":{"usedIndices":[1,2],"answers":{"alice":{"questionIndex":1,"answer":"x"}}}}, true],
  ["roulette: submit own answer", {"uid":"bob","method":"update","path":"couples/couple1/roulette/state","next":{"usedIndices":[1,2],"answers":{"alice":{"questionIndex":1,"answer":"x"},"bob":{"questionIndex":1,"answer":"y"}}},"existing":{"usedIndices":[1,2],"answers":{"alice":{"questionIndex":1,"answer":"x"}}}}, true],
  ["HOLE: roulette: forge the partner answer", {"uid":"bob","method":"update","path":"couples/couple1/roulette/state","next":{"usedIndices":[1,2],"answers":{"bob":{"questionIndex":1,"answer":"y"}}},"existing":{"usedIndices":[1,2],"answers":{"alice":{"questionIndex":1,"answer":"x"}}}}, false],
  ["roulette: create", {"uid":"bob","method":"create","path":"couples/couple1/roulette/state","next":{"usedIndices":[]}}, true],
  ["account deletion removes roulette", {"uid":"bob","method":"delete","path":"couples/couple1/roulette/state","existing":{"usedIndices":[1,2],"answers":{"alice":{"questionIndex":1,"answer":"x"}}}}, true],
  // ── other couple data: author invariants ──────────────────────────────────
  ["send a ping as yourself", {"uid":"bob","method":"create","path":"couples/couple1/pings/p9","next":{"senderUid":"bob","type":"HUG","sentAt":1,"opened":false}}, true],
  ["HOLE: send a ping as the partner", {"uid":"bob","method":"create","path":"couples/couple1/pings/p9","next":{"senderUid":"alice","type":"HUG","sentAt":1,"opened":false}}, false],
  ["HOLE: rewrite the sender of a ping", {"uid":"bob","method":"update","path":"couples/couple1/pings/p1","next":{"senderUid":"alice","type":"HEART","sentAt":1,"opened":false},"existing":{"senderUid":"bob","type":"HEART","sentAt":1,"opened":false}}, false],
  ["recipient opens a ping", {"uid":"alice","method":"update","path":"couples/couple1/pings/p1","next":{"senderUid":"bob","type":"HEART","sentAt":1,"opened":true},"existing":{"senderUid":"bob","type":"HEART","sentAt":1,"opened":false}}, true],
  ["HOLE: send a story as the partner", {"uid":"bob","method":"create","path":"couples/couple1/stories/s9","next":{"senderUid":"alice","photo":"x","caption":"","createdAt":1,"expiresAt":2}}, false],
  ["react to the partner story", {"uid":"alice","method":"update","path":"couples/couple1/stories/s1","next":{"senderUid":"bob","photo":"x","caption":"","createdAt":1,"expiresAt":2,"reactions":{"alice":"❤"}},"existing":{"senderUid":"bob","photo":"x","caption":"","createdAt":1,"expiresAt":2,"reactions":{}}}, true],
  ["HOLE: forge the partner story reaction", {"uid":"alice","method":"update","path":"couples/couple1/stories/s1","next":{"senderUid":"bob","photo":"x","caption":"","createdAt":1,"expiresAt":2,"reactions":{"bob":"😂"}},"existing":{"senderUid":"bob","photo":"x","caption":"","createdAt":1,"expiresAt":2,"reactions":{"bob":"❤"}}}, false],
  ["HOLE: send a time capsule as the partner", {"uid":"bob","method":"create","path":"couples/couple1/timeCapsules/t9","next":{"senderUid":"alice","title":"x","message":"y","unlockAt":1,"createdAt":1,"opened":false}}, false],
  ["open the partner time capsule", {"uid":"alice","method":"update","path":"couples/couple1/timeCapsules/t1","next":{"senderUid":"bob","title":"x","message":"y","unlockAt":1,"createdAt":1,"opened":true,"openedAt":2},"existing":{"senderUid":"bob","title":"x","message":"y","unlockAt":1,"createdAt":1,"opened":false}}, true],
  ["HOLE: send a voice letter as the partner", {"uid":"bob","method":"create","path":"couples/couple1/voiceLetters/v9","next":{"senderUid":"alice","audioBase64":"x","durationSec":1,"caption":"","createdAt":1}}, false],
  ["HOLE: post a note as the partner (PWA)", {"uid":"bob","method":"create","path":"couples/couple1/notes/n9","next":{"senderUid":"alice","text":"x","style":"yellow","sentAt":1}}, false],
  ["post a note as yourself (PWA)", {"uid":"bob","method":"create","path":"couples/couple1/notes/n9","next":{"senderUid":"bob","text":"x","style":"yellow","sentAt":1}}, true],
  ["add a todo", {"uid":"alice","method":"create","path":"couples/couple1/todos/td9","next":{"title":"x","done":false,"createdBy":"alice","createdAt":1}}, true],
  ["HOLE: add a todo in the partner name", {"uid":"alice","method":"create","path":"couples/couple1/todos/td9","next":{"title":"x","done":false,"createdBy":"bob","createdAt":1}}, false],
  ["toggle a todo", {"uid":"alice","method":"update","path":"couples/couple1/todos/td1","next":{"title":"Dinner","done":true,"createdBy":"bob","createdAt":1},"existing":{"title":"Dinner","done":false,"createdBy":"bob","createdAt":1}}, true],
  ["HOLE: re-attribute a todo", {"uid":"alice","method":"update","path":"couples/couple1/todos/td1","next":{"title":"Dinner","done":false,"createdBy":"alice","createdAt":1},"existing":{"title":"Dinner","done":false,"createdBy":"bob","createdAt":1}}, false],
  ["delete a todo", {"uid":"alice","method":"delete","path":"couples/couple1/todos/td1","existing":{"title":"Dinner","done":false,"createdBy":"bob","createdAt":1}}, true],
  ["add a memory", {"uid":"alice","method":"create","path":"couples/couple1/memories/mem9","next":{"title":"x","photo":null,"dateMillis":1,"createdBy":"alice","createdAt":1}}, true],
  ["HOLE: add a memory in the partner name", {"uid":"alice","method":"create","path":"couples/couple1/memories/mem9","next":{"title":"x","photo":null,"dateMillis":1,"createdBy":"bob","createdAt":1}}, false],
  ["delete a memory (PWA)", {"uid":"alice","method":"delete","path":"couples/couple1/memories/mem1","existing":{"title":"Trip","photo":null,"dateMillis":1,"createdBy":"bob","createdAt":1}}, true],
  ["add an event", {"uid":"alice","method":"create","path":"couples/couple1/events/e9","next":{"title":"x","dateMillis":1,"createdBy":"alice","createdAt":1}}, true],
  ["share a song", {"uid":"alice","method":"create","path":"couples/couple1/soundtrack/so9","next":{"uri":"x","source":"manual","title":"S","artist":"A","sharedBy":"alice","sharedAt":1,"reaction":null}}, true],
  ["HOLE: share a song in the partner name", {"uid":"alice","method":"create","path":"couples/couple1/soundtrack/so9","next":{"uri":"x","source":"manual","title":"S","artist":"A","sharedBy":"bob","sharedAt":1,"reaction":null}}, false],
  ["react to a song", {"uid":"alice","method":"update","path":"couples/couple1/soundtrack/so1","next":{"uri":"x","source":"manual","title":"Song","artist":"A","sharedBy":"bob","sharedAt":1,"reaction":"🔥"},"existing":{"uri":"x","source":"manual","title":"Song","artist":"A","sharedBy":"bob","sharedAt":1,"reaction":null}}, true],
  ["HOLE: re-attribute a song", {"uid":"alice","method":"update","path":"couples/couple1/soundtrack/so1","next":{"uri":"x","source":"manual","title":"Song","artist":"A","sharedBy":"alice","sharedAt":1,"reaction":null},"existing":{"uri":"x","source":"manual","title":"Song","artist":"A","sharedBy":"bob","sharedAt":1,"reaction":null}}, false],
  ["delete a song", {"uid":"alice","method":"delete","path":"couples/couple1/soundtrack/so1","existing":{"uri":"x","source":"manual","title":"Song","artist":"A","sharedBy":"bob","sharedAt":1,"reaction":null}}, true],
  ["create a ritual", {"uid":"alice","method":"create","path":"couples/couple1/rituals/r9","next":{"name":"Walk","createdBy":"alice","createdAt":1,"active":true,"streak":0,"longestStreak":0,"lastCompletedAt":null}}, true],
  ["HOLE: create a ritual in the partner name", {"uid":"alice","method":"create","path":"couples/couple1/rituals/r9","next":{"name":"Walk","createdBy":"bob","createdAt":1,"active":true,"streak":0}}, false],
  ["toggle a ritual", {"uid":"bob","method":"update","path":"couples/couple1/rituals/r1","next":{"name":"Walk","createdBy":"alice","createdAt":1,"active":false,"streak":0,"longestStreak":0,"lastCompletedAt":null},"existing":{"name":"Walk","createdBy":"alice","createdAt":1,"active":true,"streak":0,"longestStreak":0,"lastCompletedAt":null}}, true],
  ["complete a ritual", {"uid":"bob","method":"update","path":"couples/couple1/rituals/r1","next":{"name":"Walk","createdBy":"alice","createdAt":1,"active":true,"streak":1,"longestStreak":0,"lastCompletedAt":2},"existing":{"name":"Walk","createdBy":"alice","createdAt":1,"active":true,"streak":0,"longestStreak":0,"lastCompletedAt":null}}, true],
  ["add a ritual log", {"uid":"bob","method":"create","path":"couples/couple1/rituals/r1/logs/l9","next":{"completedBy":"bob","completedAt":2,"note":null}}, true],
  ["HOLE: add a ritual log in the partner name", {"uid":"bob","method":"create","path":"couples/couple1/rituals/r1/logs/l9","next":{"completedBy":"alice","completedAt":2,"note":null}}, false],
  ["start a call", {"uid":"bob","method":"create","path":"couples/couple1/call/current","next":{"status":"ringing","caller":"bob","video":false,"offerSdp":"v=0","answerSdp":null,"startedAt":2}}, true],
  ["answer a call", {"uid":"alice","method":"update","path":"couples/couple1/call/current","next":{"status":"accepted","caller":"bob","video":false,"offerSdp":"v=0","answerSdp":"v=0","startedAt":1},"existing":{"status":"ended","caller":"bob","video":false,"offerSdp":"v=0","answerSdp":null,"startedAt":1}}, true],
  ["hang up", {"uid":"bob","method":"update","path":"couples/couple1/call/current","next":{"status":"ended","caller":"bob","video":false,"offerSdp":"v=0","answerSdp":null,"startedAt":1},"existing":{"status":"ended","caller":"bob","video":false,"offerSdp":"v=0","answerSdp":null,"startedAt":1}}, true],
  ["add an ICE candidate", {"uid":"bob","method":"create","path":"couples/couple1/call/current/callerCandidates/c9","next":{"candidate":"x","sdpMid":"0","sdpMLineIndex":0}}, true],
  ["account deletion removes call docs", {"uid":"bob","method":"delete","path":"couples/couple1/call/current","existing":{"status":"ended","caller":"bob","video":false,"offerSdp":"v=0","answerSdp":null,"startedAt":1}}, true],
  ["account deletion removes nested candidates", {"uid":"bob","method":"delete","path":"couples/couple1/call/current/callerCandidates/c1","existing":{"candidate":"x","sdpMid":"0","sdpMLineIndex":0}}, true],
  ["account deletion removes ritual logs", {"uid":"bob","method":"delete","path":"couples/couple1/rituals/r1/logs/l1","existing":{"completedBy":"alice","completedAt":1,"note":null}}, true],
  // ── invites ───────────────────────────────────────────────────────────────
  ["signed-in user reads an invite", {"uid":"carol","method":"get","path":"invites/XYZ789"}, true],
  ["create an invite for your own couple", {"uid":"dave","method":"create","path":"invites/NEW111","next":{"coupleId":"forming1","createdBy":"dave"}}, true],
  ["HOLE: create an invite for a couple you are not in", {"uid":"dave","method":"create","path":"invites/NEW112","next":{"coupleId":"couple1","createdBy":"dave"}}, false],
  ["cannot create an invite in someone else name", {"uid":"mallory","method":"create","path":"invites/NEW113","next":{"coupleId":"forming1","createdBy":"dave"}}, false],
  ["cannot create an invite with extra fields", {"uid":"dave","method":"create","path":"invites/NEW114","next":{"coupleId":"forming1","createdBy":"dave","note":"x"}}, false],
  ["creator burns the invite", {"uid":"dave","method":"delete","path":"invites/XYZ789","existing":{"coupleId":"forming1","createdBy":"dave"}}, true],
  ["member burns the invite", {"uid":"bob","method":"delete","path":"invites/ABC234","existing":{"coupleId":"couple1","createdBy":"alice"}}, true],
  ["HOLE: stranger burns an invite", {"uid":"mallory","method":"delete","path":"invites/XYZ789","existing":{"coupleId":"forming1","createdBy":"dave"}}, false],
  ["stranger who read a forming couple cannot burn its invite", {"uid":"carol","method":"delete","path":"invites/XYZ789","existing":{"coupleId":"forming1","createdBy":"dave"}}, false],
  // ── profiles ──────────────────────────────────────────────────────────────
  ["read own profile", {"uid":"alice","method":"get","path":"users/alice"}, true],
  ["read partner profile", {"uid":"alice","method":"get","path":"users/bob"}, true],
  ["read an unrelated profile", {"uid":"mallory","method":"get","path":"users/alice"}, false],
  ["unpaired user cannot read the forming couple owner", {"uid":"carol","method":"get","path":"users/dave"}, false],
  ["partner profile still loads when their coupleId is stale", {"uid":"alice","method":"get","path":"users/bob","patch":{"users/bob":{"displayName":"Bob","photoUrl":""}}}, true],
  ["stale coupleId does not help a stranger", {"uid":"mallory","method":"get","path":"users/bob","patch":{"users/bob":{"displayName":"Bob","photoUrl":""}}}, false],
  ["HOLE: self-assigned coupleId does not unlock a profile", {"uid":"mallory","method":"get","path":"users/alice","patch":{"users/mallory":{"displayName":"Mallory","coupleId":"couple1"}}}, false],
  ["HOLE: self-assigned coupleId does not unlock the partner profile", {"uid":"mallory","method":"get","path":"users/bob","patch":{"users/mallory":{"displayName":"Mallory","coupleId":"couple1"}}}, false],
  ["HOLE: self-assigned coupleId does not unlock a stale profile", {"uid":"mallory","method":"get","path":"users/bob","patch":{"users/mallory":{"displayName":"Mallory","coupleId":"couple1"},"users/bob":{"displayName":"Bob","photoUrl":""}}}, false],
  ["HOLE: self-assigned coupleId does not unlock couple data", {"uid":"mallory","method":"get","path":"couples/couple1/messages/m1","patch":{"users/mallory":{"displayName":"Mallory","coupleId":"couple1"}}}, false],
  ["HOLE: self-assigned coupleId does not unlock the couple doc", {"uid":"mallory","method":"get","path":"couples/couple1","patch":{"users/mallory":{"displayName":"Mallory","coupleId":"couple1"}}}, false],
  ["create own profile", {"uid":"carol","method":"create","path":"users/carol","next":{"displayName":"Carol","photoUrl":""}}, true],
  ["cannot create a profile with unknown fields", {"uid":"carol","method":"create","path":"users/carol","next":{"displayName":"Carol","email":"c@x"}}, false],
  ["write own profile", {"uid":"alice","method":"update","path":"users/alice","next":{"displayName":"Alice A","photoUrl":"https://x/a","coupleId":"couple1","lastActiveAt":2},"existing":{"displayName":"Alice","photoUrl":"https://x/a","coupleId":"couple1","lastActiveAt":1}}, true],
  ["presence heartbeat", {"uid":"bob","method":"update","path":"users/bob","next":{"displayName":"Bob","photoUrl":"","coupleId":"couple1","lastActiveAt":5},"existing":{"displayName":"Bob","photoUrl":"","coupleId":"couple1"}}, true],
  ["heartbeat keeps working on a profile with legacy fields", {"uid":"dave","method":"update","path":"users/dave","next":{"displayName":"Dave","coupleId":"forming1","legacyField":"x","lastActiveAt":5},"existing":{"displayName":"Dave","coupleId":"forming1","legacyField":"x"}}, true],
  ["cannot add unknown fields to a profile", {"uid":"bob","method":"update","path":"users/bob","next":{"displayName":"Bob","photoUrl":"","coupleId":"couple1","nickname":"x"},"existing":{"displayName":"Bob","photoUrl":"","coupleId":"couple1"}}, false],
  ["set own coupleId", {"uid":"carol","method":"update","path":"users/carol","next":{"displayName":"Carol","coupleId":"forming1"},"existing":{"displayName":"Carol"}}, true],
  ["clear own coupleId", {"uid":"alice","method":"update","path":"users/alice","next":{"displayName":"Alice","photoUrl":"https://x/a","lastActiveAt":1},"existing":{"displayName":"Alice","photoUrl":"https://x/a","coupleId":"couple1","lastActiveAt":1}}, true],
  ["cannot write another profile", {"uid":"mallory","method":"update","path":"users/alice","next":{"displayName":"Mallory","photoUrl":"https://x/a","coupleId":"couple1","lastActiveAt":1},"existing":{"displayName":"Alice","photoUrl":"https://x/a","coupleId":"couple1","lastActiveAt":1}}, false],
  ["cannot delete another profile", {"uid":"mallory","method":"delete","path":"users/alice","existing":{"displayName":"Alice","photoUrl":"https://x/a","coupleId":"couple1","lastActiveAt":1}}, false],
  ["delete own profile", {"uid":"alice","method":"delete","path":"users/alice","existing":{"displayName":"Alice","photoUrl":"https://x/a","coupleId":"couple1","lastActiveAt":1}}, true],
];

let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: 'demo-ourverse',
    firestore: { rules: readFileSync('firestore.rules', 'utf8') },
  });
});

after(async () => {
  await testEnv?.cleanup();
});

async function seed(data) {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    const firestore = context.firestore();
    await Promise.all(
      Object.entries(data).map(([path, value]) => setDoc(doc(firestore, path), value)),
    );
  });
}

function perform(context, { method, path, next }) {
  const firestore = context.firestore();
  switch (method) {
    case 'get':
      return getDoc(doc(firestore, path));
    case 'list':
      return getDocs(collection(firestore, path));
    // setDoc is a create when the document does not exist and an update when
    // it does, which is exactly how the rules see the two methods.
    case 'create':
    case 'update':
      return setDoc(doc(firestore, path), next);
    case 'delete':
      return deleteDoc(doc(firestore, path));
    default:
      throw new Error(`unknown method ${method}`);
  }
}

for (const [name, request, allowed] of CASES) {
  test(name, async () => {
    const data = { ...SEED, ...(request.patch ?? {}) };
    if (request.method === 'create') {
      delete data[request.path];
    } else if (request.existing !== undefined) {
      data[request.path] = request.existing;
    }

    await testEnv.clearFirestore();
    await seed(data);

    const context = request.uid
      ? testEnv.authenticatedContext(request.uid)
      : testEnv.unauthenticatedContext();
    const operation = perform(context, request);
    if (allowed) {
      await assertSucceeds(operation);
    } else {
      await assertFails(operation);
    }
  });
}
