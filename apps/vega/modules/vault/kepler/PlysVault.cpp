#include "PlysVault.h"

#include <apmf/apmf_base.h>
#include <apmf/array.h>
#include <apmf/iface/com/amazon/kepler/crypto/ICrypto.h>
#include <apmf/iface/com/amazon/kepler/crypto/IDecryptionContext.h>
#include <apmf/iface/com/amazon/kepler/crypto/IEncryptionContext.h>
#include <apmf/iface/com/amazon/kepler/crypto/IGcmContextBuilder.h>
#include <apmf/iface/com/amazon/kepler/crypto/IKeyWithPurpose.h>
#include <apmf/iface/com/amazon/kepler/crypto/ISymmetricAlgorithm.h>
#include <apmf/iface/com/amazon/kepler/crypto/ISymmetricKey.h>
#include <apmf/iface/com/amazon/kepler/crypto/ISymmetricKeyBuilder.h>
#include <apmf/iface/com/amazon/kepler/keystore/BlockMode.h>
#include <apmf/iface/com/amazon/kepler/keystore/IKeystore.h>
#include <apmf/iface/com/amazon/kepler/keystore/IKeystoreKey.h>
#include <apmf/iface/com/amazon/kepler/keystore/IKeystoreSymmetricKeyBuilder.h>
#include <apmf/process.h>
#include <apmf/ptr.h>
#include <apmf/string.h>
#include <fcntl.h>
#include <sys/stat.h>
#include <unistd.h>

#include <cerrno>
#include <cstdint>
#include <cstdio>
#include <functional>
#include <mutex>
#include <optional>
#include <stdexcept>
#include <thread>
#include <utility>
#include <vector>

namespace plys {
namespace {

using namespace apmf::iface::com::amazon::kepler::crypto;
using namespace apmf::iface::com::amazon::kepler::keystore;
using Bytes = std::vector<std::uint8_t>;

constexpr char KEY_NAME[] = "plys.session";
constexpr char FILE_PATH[] = "/data/session.bin";
constexpr char TEMPORARY_PATH[] = "/data/session.tmp";
constexpr std::size_t IV_SIZE = 12;
constexpr std::int32_t TAG_SIZE = 16;

std::mutex vaultMutex;

apmf::Ptr<IKeystore> keystore() {
    return apmf::GetProcessObject()
        ->getComponent("/com.amazon.kepler.keystore.keyvault")
        .QueryInterface<IKeystore>();
}

apmf::Ptr<ICrypto> crypto() {
    return apmf::GetProcessObject()->getComponent("/com.amazon.kepler.crypto.keyvault").QueryInterface<ICrypto>();
}

/** The key, or null when there is none. */
apmf::Ptr<IKeystoreKey> findKey(apmf::Ptr<IKeystore> const& store) {
    // `getKey` does not tell a missing key from a failure: according to Amazon, KeyVault never throws NoSuchKeyError.
    for (auto const& key : store->getAllKeys()) {
        if (std::string(key->getName().c_str()) == KEY_NAME) {
            return key;
        }
    }
    return nullptr;
}

apmf::Ptr<ISymmetricKey> createKey(apmf::Ptr<IKeystore> const& store, apmf::Ptr<ICrypto> const& cipher) {
    auto builder = store->makeSymmetricKeyBuilder()->name(KEY_NAME)->addBlockMode(BlockMode::GCM);
    apmf::Array<apmf::String> purposes;
    purposes.push_back(IKeyWithPurpose::ENCRYPT);
    purposes.push_back(IKeyWithPurpose::DECRYPT);
    return builder->algorithm(cipher->getSymmetricAlgorithmByName(ISymmetricAlgorithm::AES256))
        ->purposes(purposes)
        ->exportable(false)
        ->buildGenerated();
}

apmf::Ptr<IGcmContextBuilder> gcm(apmf::Ptr<ICrypto> const& cipher, Bytes const& iv, apmf::Ptr<ISymmetricKey> const& key) {
    auto builder = cipher->makeGcmCipherContextBuilder(cipher->getSymmetricAlgorithmByName(ISymmetricAlgorithm::AES256));
    builder->tagLength(TAG_SIZE);
    builder->iv({iv.data(), iv.size()});
    builder->key(key);
    return builder;
}

std::optional<Bytes> readFile() {
    FILE* file = std::fopen(FILE_PATH, "rb");
    if (!file) {
        if (errno == ENOENT) {
            return std::nullopt;
        }
        throw std::runtime_error("open");
    }
    Bytes content;
    std::uint8_t buffer[1024];
    while (std::size_t const count = std::fread(buffer, 1, sizeof buffer, file)) {
        content.insert(content.end(), buffer, buffer + count);
    }
    bool const failed = std::ferror(file) != 0;
    std::fclose(file);
    if (failed) {
        throw std::runtime_error("read");
    }
    return content;
}

/** Replaces the file at once: a power cut leaves the old content or the new one. */
void writeFile(Bytes const& content) {
    int const file = ::open(TEMPORARY_PATH, O_WRONLY | O_CREAT | O_TRUNC | O_CLOEXEC, 0600);
    if (file < 0) {
        throw std::runtime_error("create");
    }
    bool const written = ::write(file, content.data(), content.size()) == static_cast<ssize_t>(content.size());
    bool const synced = written && ::fsync(file) == 0;
    ::close(file);
    if (!synced || std::rename(TEMPORARY_PATH, FILE_PATH) != 0) {
        ::unlink(TEMPORARY_PATH);
        throw std::runtime_error("write");
    }
}

void deleteFile() {
    if (::unlink(FILE_PATH) != 0 && errno != ENOENT) {
        throw std::runtime_error("delete");
    }
}

std::optional<std::string> readSecret() {
    auto const content = readFile();
    if (!content) {
        return std::nullopt;
    }
    if (content->size() < IV_SIZE + TAG_SIZE) {
        throw std::runtime_error("truncated");
    }
    auto const key = findKey(keystore());
    if (!key) {
        throw std::runtime_error("key missing");
    }
    Bytes const iv(content->begin(), content->begin() + IV_SIZE);
    auto const plain = gcm(crypto(), iv, key.QueryInterface<ISymmetricKey>())
                           ->buildDecryptionContext()
                           ->decrypt({content->data() + IV_SIZE, content->size() - IV_SIZE});
    return std::string(plain.begin(), plain.end());
}

void saveSecret(std::string const& value) {
    auto const store = keystore();
    auto const cipher = crypto();
    auto const existing = findKey(store);
    auto const key = existing ? existing.QueryInterface<ISymmetricKey>() : createKey(store, cipher);
    auto const random = cipher->getRandom(IV_SIZE);
    Bytes content(random.begin(), random.end());
    if (content.size() != IV_SIZE) {
        throw std::runtime_error("random");
    }
    auto const encrypted =
        gcm(cipher, content, key)
            ->buildEncryptionContext()
            ->encrypt({reinterpret_cast<std::uint8_t const*>(value.data()), value.size()});
    content.insert(content.end(), encrypted.begin(), encrypted.end());
    writeFile(content);
}

void clearSecret() {
    deleteFile();
    try {
        auto const store = keystore();
        if (auto const key = findKey(store)) {
            store->removeKey(key);
        }
    } catch (...) {
        // The secret is gone with the file: a key left behind protects nothing, and the next secret can use it.
    }
}

tm::Promise run(std::function<void(tm::Promise&)> work) {
    return tm::Promise([work = std::move(work)](std::shared_ptr<tm::Promise> promise) {
        std::thread([work, promise] {
            std::lock_guard<std::mutex> const lock(vaultMutex);
            try {
                work(*promise);
            } catch (std::exception const& error) {
                promise->reject(tm::Error(std::string("PlysVault: ") + error.what()));
            } catch (...) {
                promise->reject(tm::Error("PlysVault: unknown error"));
            }
        }).detach();
    });
}

}  // namespace

PlysVault::PlysVault() : tm::KeplerTurboModule("PlysVault") {}

void PlysVault::aggregateMethods(tm::MethodAggregator<tm::KeplerTurboModule>& methods) const noexcept {
    methods.addMethod("read", 0, &PlysVault::read);
    methods.addMethod("save", 1, &PlysVault::save);
    methods.addMethod("clear", 0, &PlysVault::clear);
}

tm::Promise PlysVault::read() {
    return run([](tm::Promise& promise) {
        tm::JSObject result;
        if (auto const value = readSecret()) {
            result["value"] = *value;
        }
        promise.resolve(result);
    });
}

tm::Promise PlysVault::save(std::string value) {
    return run([value = std::move(value)](tm::Promise& promise) {
        saveSecret(value);
        promise.resolve();
    });
}

tm::Promise PlysVault::clear() {
    return run([](tm::Promise& promise) {
        clearSecret();
        promise.resolve();
    });
}

}  // namespace plys
