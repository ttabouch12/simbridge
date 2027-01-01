// Loads Firefox Translations models with slimt and translates text, for the app and the test program.
#pragma once
#include <algorithm>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

#include "slimt/Frontend.hh"
#include "slimt/Io.hh"
#include "slimt/Model.hh"

namespace translate {

using ModelPtr = std::shared_ptr<slimt::Model>;

/** How many layers the model file really has: the "tiny" and "base-memory" models differ. */
inline size_t layers(const std::vector<slimt::io::Item>& items, const std::string& prefix) {
  size_t max = 0;
  for (const auto& item : items) {
    if (item.name.rfind(prefix, 0) != 0) continue;
    size_t n = 0, i = prefix.size();
    while (i < item.name.size() && i < prefix.size() + 2 && item.name[i] >= '0' && item.name[i] <= '9') n = n * 10 + (item.name[i++] - '0');
    max = std::max(max, n);
  }
  return max;
}

/** [target] is empty when both languages share one vocabulary. */
inline ModelPtr load(const std::string& model, const std::string& lex, const std::string& source, const std::string& target) {
  slimt::Model::Config config = slimt::preset::tiny();
  {
    slimt::io::MmapFile file(model);
    auto items = slimt::io::load_items(file.data());
    config.encoder_layers = layers(items, "encoder_l");
    config.decoder_layers = layers(items, "decoder_l");
  }
  if (config.encoder_layers == 0 || config.decoder_layers == 0) throw std::runtime_error("not a translation model");
  slimt::Package<std::string> files{.model = model, .vocabulary = source, .target_vocabulary = target, .shortlist = lex, .ssplit = ""};
  return std::make_shared<slimt::Model>(config, files);
}

/** Translates with [first], then with [second] when there is one (through English). One text at a time. */
inline std::string run(const ModelPtr& first, const ModelPtr& second, std::string text) {
  static std::mutex lock;
  std::lock_guard<std::mutex> guard(lock);
  slimt::Config config;
  config.cache_size = 0;   // nothing of a call or text stays in memory
  slimt::Blocking service(config);
  slimt::Options options;
  std::vector<std::string> in;
  in.push_back(std::move(text));
  auto out = second ? service.pivot(first, second, std::move(in), options) : service.translate(first, std::move(in), options);
  return out.empty() ? std::string() : out[0].target.text;
}

}  // namespace translate