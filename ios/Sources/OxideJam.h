// The Rust library in oxide-jam-android.
#include <stdint.h>

void oxide_jam_call(const char *request);
// Null when nothing came in time; otherwise free it with oxide_jam_free.
char *oxide_jam_next(uint64_t timeout_ms);
void oxide_jam_free(char *event);
