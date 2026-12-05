#include "anivio_provider_keys.h"

#if defined(_WIN32)
#define PROVIDER_EXPORT __declspec(dllexport)
#define PROVIDER_CALL __stdcall
#else
#define PROVIDER_EXPORT __attribute__((visibility("default")))
#define PROVIDER_CALL
#endif

/* JNI only passes opaque pointers and primitive values here. No JVM or CRT calls are needed. */
PROVIDER_EXPORT long long PROVIDER_CALL
Java_com_nuvio_app_features_plugins_ProviderKeyNative_readWord(
    void *env, void *type, int slot, int word
) {
    (void)env;
    (void)type;
    if (word == -1) return anivio_provider_keys_available();
    return (long long)anivio_provider_key_word(slot, word);
}
