// Configuración de Firebase Web para CHEMA POS & ERP
// Proyecto y Base de Datos Firestore compartidos con la app Android:
// - Project ID: gen-lang-client-0681210388
// - Firestore Database ID: ai-studio-android-chema-660363ea-87eb-42b5-a404-9660a5fca173
//
// Paso rápido: En Firebase Console -> Configuración del proyecto -> Tus apps -> Agregar app Web (</>),
// copia tu apiKey y appId aquí (o pégalos directamente desde la pantalla de inicio de la app web).

export const FIRESTORE_DATABASE_ID = 'ai-studio-android-chema-660363ea-87eb-42b5-a404-9660a5fca173';

export const DEFAULT_FIREBASE_CONFIG = {
  apiKey: 'REEMPLAZA_CON_TU_WEB_API_KEY',
  authDomain: 'gen-lang-client-0681210388.firebaseapp.com',
  projectId: 'gen-lang-client-0681210388',
  storageBucket: 'gen-lang-client-0681210388.firebasestorage.app',
  messagingSenderId: '876645376191',
  appId: 'REEMPLAZA_CON_TU_WEB_APP_ID'
};

const STORAGE_KEY = 'chema_web_firebase_config_v1';

export function isFirebaseConfigValid(cfg) {
  if (!cfg || !cfg.apiKey || !cfg.projectId || !cfg.appId) return false;
  return (
    !String(cfg.apiKey).includes('REEMPLAZA_') &&
    !String(cfg.appId).includes('REEMPLAZA_') &&
    String(cfg.apiKey).trim().length > 10 &&
    String(cfg.appId).trim().length > 10
  );
}

export function loadActiveFirebaseConfig() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      if (isFirebaseConfigValid(parsed)) {
        return {
          ...DEFAULT_FIREBASE_CONFIG,
          ...parsed,
          databaseId: parsed.databaseId || FIRESTORE_DATABASE_ID
        };
      }
    }
  } catch {
    // ignore storage parse failure
  }
  return {
    ...DEFAULT_FIREBASE_CONFIG,
    databaseId: FIRESTORE_DATABASE_ID
  };
}

export function saveLocalFirebaseConfig(cfg) {
  localStorage.setItem(STORAGE_KEY, JSON.stringify({
    apiKey: String(cfg.apiKey || '').trim(),
    authDomain: String(cfg.authDomain || DEFAULT_FIREBASE_CONFIG.authDomain).trim(),
    projectId: String(cfg.projectId || DEFAULT_FIREBASE_CONFIG.projectId).trim(),
    storageBucket: String(cfg.storageBucket || DEFAULT_FIREBASE_CONFIG.storageBucket).trim(),
    messagingSenderId: String(cfg.messagingSenderId || DEFAULT_FIREBASE_CONFIG.messagingSenderId).trim(),
    appId: String(cfg.appId || '').trim(),
    databaseId: String(cfg.databaseId || FIRESTORE_DATABASE_ID).trim()
  }));
}

export function clearLocalFirebaseConfig() {
  localStorage.removeItem(STORAGE_KEY);
}

export function parseFirebaseConfigSnippet(rawText) {
  const text = String(rawText || '').trim();
  if (!text) return null;

  // Accept JSON or JS object snippet pasted from Firebase Console
  const keys = ['apiKey', 'authDomain', 'projectId', 'storageBucket', 'messagingSenderId', 'appId', 'databaseId'];
  const out = { ...DEFAULT_FIREBASE_CONFIG, databaseId: FIRESTORE_DATABASE_ID };
  let foundAny = false;

  try {
    const asJson = JSON.parse(text);
    keys.forEach((k) => {
      if (asJson[k]) {
        out[k] = String(asJson[k]).trim();
        foundAny = true;
      }
    });
  } catch {
    keys.forEach((k) => {
      const re = new RegExp(`["']?${k}["']?\\s*:\\s*["']([^"']+)["']`, 'i');
      const m = text.match(re);
      if (m && m[1]) {
        out[k] = m[1].trim();
        foundAny = true;
      }
    });
  }
  return foundAny && isFirebaseConfigValid(out) ? out : null;
}
