const questions = [
  {
    prompt: "Which data structure uses First-In, First-Out (FIFO) ordering?",
    options: ["Stack", "Queue", "Binary Tree", "Hash Table"],
    answerIndex: 1,
    explanation: "A Queue processes elements in FIFO order—the first item added is the first removed."
  },
  {
    prompt: "What is the SI unit of electrical resistance?",
    options: ["Volt", "Ampere", "Ohm", "Watt"],
    answerIndex: 2,
    explanation: "Electrical resistance is measured in Ohms (Ω), defined as volts per ampere."
  },
  {
    prompt: "If 3x + 7 = 22, what is the value of x?",
    options: ["3", "4", "5", "6"],
    answerIndex: 2,
    explanation: "Subtracting 7 gives 3x = 15, so x = 5."
  }
];

const progressEl = document.getElementById("quiz-progress");
const questionEl = document.getElementById("quiz-question");
const optionsEl = document.getElementById("quiz-options");
const feedbackEl = document.getElementById("quiz-feedback");
const scoreEl = document.getElementById("quiz-score");
const nextBtn = document.getElementById("quiz-next");

let currentIndex = 0;
let score = 0;

function renderQuestion() {
  const q = questions[currentIndex];
  progressEl.textContent = `Question ${currentIndex + 1} of ${questions.length}`;
  questionEl.textContent = q.prompt;
  feedbackEl.textContent = "";
  nextBtn.hidden = true;
  optionsEl.innerHTML = "";

  q.options.forEach((option, index) => {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "quiz-option";
    button.textContent = option;
    button.addEventListener("click", () => handleSelect(index));
    optionsEl.appendChild(button);
  });
}

function handleSelect(selectedIndex) {
  const q = questions[currentIndex];
  const buttons = optionsEl.querySelectorAll(".quiz-option");

  buttons.forEach((btn, idx) => {
    btn.disabled = true;
    if (idx === q.answerIndex) {
      btn.classList.add("correct");
    } else if (idx === selectedIndex) {
      btn.classList.add("wrong");
    }
  });

  if (selectedIndex === q.answerIndex) {
    score += 1;
    feedbackEl.textContent = `Correct! ${q.explanation}`;
  } else {
    feedbackEl.textContent = `Not quite. ${q.explanation}`;
  }

  scoreEl.textContent = `Score: ${score} / ${questions.length}`;
  nextBtn.textContent =
    currentIndex < questions.length - 1 ? "Next Question" : "Restart Quiz";
  nextBtn.hidden = false;
}

nextBtn.addEventListener("click", () => {
  if (currentIndex < questions.length - 1) {
    currentIndex += 1;
  } else {
    currentIndex = 0;
    score = 0;
    scoreEl.textContent = `Score: 0 / ${questions.length}`;
  }
  renderQuestion();
});

if (navigator.userAgent.includes("PorikkhaDeiApp")) {
  document.body.classList.add("is-android-app");
} else {
  fetch("/version.json", { cache: "no-store" })
    .then((res) => (res.ok ? res.json() : null))
    .then((data) => {
      if (!data || !data.versionName) return;
      const versionLabel = document.getElementById("apk-version-label");
      if (versionLabel) {
        versionLabel.textContent = `Android App · v${data.versionName}`;
      }
    })
    .catch(() => {});
}

renderQuestion();
