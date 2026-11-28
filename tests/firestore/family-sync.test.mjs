import assert from 'node:assert/strict';
import { randomUUID } from 'node:crypto';
import { readFile } from 'node:fs/promises';
import { test } from 'node:test';
import { initializeTestEnvironment } from '@firebase/rules-unit-testing';
import { deleteDoc, doc, onSnapshot, setDoc, updateDoc } from 'firebase/firestore';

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
