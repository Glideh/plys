#include <Kepler/turbomodule/KeplerTurboModuleRegistration.h>

#include "PlysVault.h"

extern "C" {
__attribute__((visibility("default"))) void autoLinkKeplerTurboModulesV1() noexcept {
    // The macro does not accept a qualified name.
    using namespace plys;
    KEPLER_REGISTER_TURBO_MODULE(PlysVault);
}
}
