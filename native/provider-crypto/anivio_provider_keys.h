#pragma once

#include "provider_keys_generated.h"

static inline int anivio_provider_keys_available(void) {
    return ANIVIO_PROVIDER_KEYS_READY;
}

static inline unsigned long long anivio_provider_key_word(int slot, int word) {
#if ANIVIO_PROVIDER_KEYS_READY
    if (slot != 0 && slot != 1) return 0;
    if (word < 0 || word >= 4) return 0;
    const volatile unsigned char *a = slot == 0 ? provider_0_0 : provider_1_0;
    const volatile unsigned char *b = slot == 0 ? provider_0_1 : provider_1_1;
    const volatile unsigned char *c = slot == 0 ? provider_0_2 : provider_1_2;
    unsigned long long result = 0;
    for (int i = 0; i < 8; ++i) {
        const int index = word * 8 + i;
        result |= (unsigned long long)(a[index] ^ b[index] ^ c[index]) << (i * 8);
    }
    return result;
#else
    (void)slot;
    (void)word;
    return 0;
#endif
}
