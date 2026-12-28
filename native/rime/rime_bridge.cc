// librime for the keyboard: setup, deployment and sessions through the
// public C API, and the menu through librime's own classes, which are the
// only place a candidate says how much of the input it covers. That span is
// what the keyboard's prefix commit needs: picking 你 for `nihao` writes 你
// and keeps `hao` composing.
//
// All entry points serialize on [g_mutex] so background startup/shutdown and
// UI-thread queries can never race on librime's process-global service.
#include "rime_bridge.h"

#include <algorithm>
#include <mutex>

#include <rime_api.h>
#include <rime/candidate.h>
#include <rime/composition.h>
#include <rime/context.h>
#include <rime/deployer.h>
#include <rime/menu.h>
#include <rime/segmentation.h>
#include <rime/service.h>
#include <rime/setup.h>

namespace deepkey {
namespace {

enum class Lifecycle {
    kStopped,
    kStarted,
    kDeploying,
};

RimeApi* api() {
    static RimeApi* instance = rime_get_api();
    return instance;
}

// RimeTraits points at these, and librime copies them during setup; kept
// alive anyway, since the deployer reads its paths again on every task.
std::string g_shared;
std::string g_user;
std::string g_version;
Lifecycle g_state = Lifecycle::kStopped;
std::mutex g_mutex;

void FillTraits(RimeTraits* traits, const Paths& paths) {
    g_shared = paths.shared_dir;
    g_user = paths.user_dir;
    g_version = paths.version;
    traits->shared_data_dir = g_shared.c_str();
    traits->user_data_dir = g_user.c_str();
    traits->distribution_name = "DeepKey";
    traits->distribution_code_name = "deepkey";
    traits->distribution_version = g_version.c_str();
    traits->app_name = "rime.deepkey";
    // Logging is disabled in this build; keep these benign defaults.
    traits->min_log_level = 3;
    traits->log_dir = "";
}

void StopLocked() {
    if (g_state == Lifecycle::kStopped) return;
    api()->finalize();
    g_state = Lifecycle::kStopped;
}

}  // namespace

bool Start(const Paths& paths) {
    std::lock_guard<std::mutex> lock(g_mutex);
    StopLocked();
    RIME_STRUCT(RimeTraits, traits);
    FillTraits(&traits, paths);
    api()->setup(&traits);
    try {
        api()->initialize(&traits);
        // The installation id the user dictionaries are keyed by. Nothing else of
        // the maintenance pass: schemas are compiled by an explicit deploy, never
        // behind the keyboard's back.
        rime::LoadModules(rime::kDeployerModules);
        rime::Service::instance().deployer().RunTask("installation_update");
    } catch (...) {
        api()->finalize();
        g_state = Lifecycle::kStopped;
        throw;
    }
    g_state = Lifecycle::kStarted;
    return true;
}

void Stop() {
    std::lock_guard<std::mutex> lock(g_mutex);
    StopLocked();
}

void BeginDeploy(const Paths& paths) {
    std::lock_guard<std::mutex> lock(g_mutex);
    StopLocked();
    RIME_STRUCT(RimeTraits, traits);
    FillTraits(&traits, paths);
    api()->setup(&traits);
    try {
        api()->deployer_initialize(&traits);
        rime::Service::instance().deployer().RunTask("installation_update");
    } catch (...) {
        api()->finalize();
        g_state = Lifecycle::kStopped;
        throw;
    }
    g_state = Lifecycle::kDeploying;
}

bool DeploySchema(const std::string& schema_file) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_state != Lifecycle::kDeploying) return false;
    return api()->deploy_schema(schema_file.c_str());
}

bool DeployConfig(const std::string& file_name, const std::string& version_key) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_state != Lifecycle::kDeploying) return false;
    return api()->deploy_config_file(file_name.c_str(), version_key.c_str());
}

uint64_t CreateSession() {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_state != Lifecycle::kStarted) return 0;
    return api()->create_session();
}

void DestroySession(uint64_t session) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_state != Lifecycle::kStarted || session == 0) return;
    api()->destroy_session(session);
}

bool SelectSchema(uint64_t session, const std::string& schema_id) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_state != Lifecycle::kStarted || session == 0) return false;
    return api()->select_schema(session, schema_id.c_str());
}

void SetOption(uint64_t session, const std::string& option, bool value) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_state != Lifecycle::kStarted || session == 0) return;
    api()->set_option(session, option.c_str(), value ? True : False);
}

bool SetInput(uint64_t session, const std::string& input) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_state != Lifecycle::kStarted || session == 0) return false;
    rime::an<rime::Session> s = rime::Service::instance().GetSession(session);
    if (!s) return false;
    // Keep librime's incremental prefix segmentation cache whenever there is
    // no confirmed prefix from a prior selection. Clearing unconditionally
    // discards cached segments and forces a full re-parse on every keystroke.
    rime::Context* ctx = s->context();
    if (ctx && !ctx->composition().empty() &&
        ctx->composition().GetConfirmedPosition() > 0) {
        api()->clear_composition(session);
    }
    return api()->set_input(session, input.c_str());
}

bool GetMenu(uint64_t session, size_t limit, Menu* menu, bool include_comments) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!menu) return false;
    menu->start = 0;
    menu->texts.clear();
    menu->comments.clear();
    menu->ends.clear();
    if (g_state != Lifecycle::kStarted || session == 0) return false;
    rime::an<rime::Session> s = rime::Service::instance().GetSession(session);
    if (!s) return false;
    rime::Context* ctx = s->context();
    if (!ctx) return false;
    rime::Composition& composition = ctx->composition();
    if (composition.empty()) return true;
    // What the earlier picks of this input chose ends here; everything from
    // there on is still the user's to choose.
    const size_t chosen = composition.GetConfirmedPosition();
    menu->start = chosen;
    rime::Segment& segment = composition.back();
    if (!segment.menu) return true;
    // Segments between the last pick and the one being composed (a
    // punctuation key inside the input splits it) commit as their best guess
    // along with whatever is picked here, so each candidate carries them.
    std::string guessed;
    std::string guessed_comment;
    for (const rime::Segment& seg : composition) {
        if (&seg == &segment || seg.start < chosen || seg.status >= rime::Segment::kSelected) continue;
        if (auto cand = seg.GetSelectedCandidate()) {
            guessed += cand->text();
            if (include_comments) {
                const std::string& seg_comment = cand->comment();
                if (!seg_comment.empty()) {
                    if (!guessed_comment.empty()) guessed_comment += ' ';
                    guessed_comment += seg_comment;
                }
            }
        }
    }
    const size_t count = segment.menu->Prepare(limit);
    const size_t n = std::min(count, limit);
    const size_t comment_limit = include_comments ? std::min(n, kMaxMenuComments) : 0;
    menu->texts.reserve(n);
    menu->ends.reserve(n);
    if (comment_limit > 0) menu->comments.reserve(comment_limit);
    for (size_t i = 0; i < n; ++i) {
        rime::an<rime::Candidate> cand = segment.menu->GetCandidateAt(i);
        if (!cand) break;
        if (guessed.empty()) {
            menu->texts.push_back(cand->text());
        } else {
            menu->texts.push_back(guessed + cand->text());
        }
        if (i < comment_limit) {
            if (guessed_comment.empty()) {
                menu->comments.push_back(cand->comment());
            } else if (cand->comment().empty()) {
                menu->comments.push_back(guessed_comment);
            } else {
                menu->comments.push_back(guessed_comment + ' ' + cand->comment());
            }
        }
        menu->ends.push_back(static_cast<int32_t>(cand->end()));
    }
    return true;
}

bool Select(uint64_t session, size_t index, std::string* committed) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!committed) return false;
    committed->clear();
    if (g_state != Lifecycle::kStarted || session == 0) return false;
    rime::an<rime::Session> s = rime::Service::instance().GetSession(session);
    if (!s) return false;
    rime::Context* ctx = s->context();
    if (!ctx) return false;
    s->ResetCommitText();
    if (!ctx->Select(index)) return false;
    // An express editor commits as soon as the input is all chosen; a fluid
    // one leaves it confirmed and waits for a key. The keyboard has no such
    // key, so it commits here, which is also what makes the user dictionary
    // learn the phrase.
    if (s->commit_text().empty() && !ctx->input().empty()) {
        const size_t confirmed = ctx->composition().GetConfirmedPosition();
        const std::string& input = ctx->input();
        if (confirmed > 0 && confirmed < input.length() &&
            input.find_first_not_of('\'', confirmed) == std::string::npos) {
            // Drop trailing syllable delimiters (e.g. T9 "64'" after selecting
            // the confirmed word) so CommitComposition() records userdb
            // learning without appending literal "'" to commit_text.
            const size_t trailing = input.length() - confirmed;
            if (ctx->caret_pos() != input.length()) {
                ctx->set_caret_pos(input.length());
            }
            ctx->PopInput(trailing);
        }
        if (!ctx->input().empty() &&
            ctx->composition().GetConfirmedPosition() >= ctx->input().length()) {
            s->CommitComposition();
        }
    }
    *committed = s->commit_text();
    if (!committed->empty()) s->ResetCommitText();
    return true;
}

void Clear(uint64_t session) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (g_state != Lifecycle::kStarted || session == 0) return;
    api()->clear_composition(session);
}

std::string Version() {
    std::lock_guard<std::mutex> lock(g_mutex);
    const char* version = api()->get_version();
    return version ? version : "";
}

}  // namespace deepkey
