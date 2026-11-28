import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';
import { assertFails, initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { deleteDoc, doc, getDocFromServer, onSnapshot, setDoc, updateDoc } from 'firebase/firestore';

// Start the Firestore emulator, set FIRESTORE_EMULATOR_HOST, then run npm test here.
test('가족이 수정한 일정이 어르신 계정에 실시간 반영된다', async () => {
  const rules = await readFile(new URL('../../life-guide.firestore.rules', import.meta.url), 'utf8');
  const env = await initializeTestEnvironment({ projectId: 'demo-life-guide', firestore: { rules } });
  const elderId = randomUUID();
  const familyId = randomUUID();
  const elder = env.authenticatedContext(elderId).firestore();
  const family = env.authenticatedContext(familyId).firestore();
  const consent = doc(elder, 'lifeGuideUsers', elderId, 'scheduleEditors', familyId);
  const path = ['lifeGuideUsers', elderId, 'schedules', 'walk'];
  const original = { title: '산책', date: '2026-11-28', minutes: 720, repeat: 'ONCE', steps: [], reminder: true };
  let unsubscribe;
  try {
    await setDoc(consent, { active: true });
    await setDoc(doc(elder, ...path), original);
    await new Promise((resolve, reject) => {
      const timeout = setTimeout(() => reject(new Error('어르신 계정의 일정 수신 시간 초과')), 12000);
      let initialSeen = false;
      function finish(error) {
        clearTimeout(timeout);
        if (error) reject(error);
        else resolve();
      }
      unsubscribe = onSnapshot(doc(elder, ...path), { includeMetadataChanges: true }, async snap => {
        if (snap.metadata.fromCache || snap.metadata.hasPendingWrites) return;
        try {
          if (!initialSeen) {
            assert.deepEqual(snap.data(), original);
            initialSeen = true;
            await updateDoc(doc(family, ...path), { title: '저녁 산책', minutes: 1080 });
          } else {
            assert.deepEqual(snap.data(), { ...original, title: '저녁 산책', minutes: 1080 });
            finish();
          }
        } catch (error) { finish(error); }
      }, finish);
    });
  } finally {
    unsubscribe?.();
    try {
      await deleteDoc(doc(elder, ...path));
      await deleteDoc(consent);
    } finally {
      await env.cleanup();
    }
  }
});

test('연결 동의 전에는 가족이 어르신 일정을 읽거나 수정할 수 없다', async () => {
  const rules = await readFile(new URL('../../life-guide.firestore.rules', import.meta.url), 'utf8');
  const env = await initializeTestEnvironment({ projectId: 'demo-life-guide', firestore: { rules } });
  const elderId = randomUUID();
  const elder = env.authenticatedContext(elderId).firestore();
  const family = env.authenticatedContext(randomUUID()).firestore();
  const path = ['lifeGuideUsers', elderId, 'schedules', 'walk'];
  const elderSchedule = doc(elder, ...path);
  const familySchedule = doc(family, ...path);

  try {
    // 어르신이 일정을 만들고, 가족 연결에는 아직 동의하지 않은 상태다.
    await setDoc(elderSchedule, {
      title: '산책', date: '2026-11-28', minutes: 720,
      repeat: 'ONCE', steps: [], reminder: true
    });

    await assertFails(getDocFromServer(familySchedule));
    await assertFails(updateDoc(familySchedule, { title: '저녁 산책' }));

    const saved = await getDocFromServer(elderSchedule);
    assert.equal(saved.get('title'), '산책');
  } finally {
    try {
      await deleteDoc(elderSchedule);
    } finally {
      await env.cleanup();
    }
  }
});
