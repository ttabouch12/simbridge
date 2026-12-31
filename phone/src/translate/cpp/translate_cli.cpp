#include <chrono>
#include <iostream>

#include "translate.h"

int main(int argc, char** argv) {
  if (argc < 5) { std::cerr << "translate_cli <model> <lex> <src vocab> <trg vocab or -> [the same four again]\n"; return 2; }
  auto arg = [&](int i) { return std::string(argv[i]) == "-" ? std::string() : std::string(argv[i]); };
  try {
    auto t = std::chrono::steady_clock::now();
    auto ms = [&] { auto n = std::chrono::steady_clock::now(); auto d = std::chrono::duration_cast<std::chrono::milliseconds>(n - t).count(); t = n; return d; };
    auto a = translate::load(arg(1), arg(2), arg(3), arg(4));
    auto b = argc >= 9 ? translate::load(arg(5), arg(6), arg(7), arg(8)) : translate::ModelPtr();
    std::cerr << "loaded in " << ms() << " ms\n";
    std::string line;
    while (std::getline(std::cin, line)) { auto out = translate::run(a, b, line); std::cout << out << "   [" << ms() << " ms]\n"; }
  } catch (const std::exception& e) { std::cerr << "error: " << e.what() << "\n"; return 1; }
}