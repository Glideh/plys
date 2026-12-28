#pragma once

#include <Kepler/turbomodule/KeplerTurboModule.h>
#include <Kepler/turbomodule/Promise.h>

#include <string>

namespace plys {

namespace tm = com::amazon::kepler::turbomodule;

/** See `Vault` in index.ts. The work runs on its own thread: KeyVault answers from another process. */
class PlysVault : public tm::KeplerTurboModule {
public:
    PlysVault();
    void aggregateMethods(tm::MethodAggregator<tm::KeplerTurboModule>& methods) const noexcept override;

    tm::Promise read();
    tm::Promise save(std::string value);
    tm::Promise clear();
};

}  // namespace plys
