#include "aidl_language.h"
#include <stdio.h>
#include <stdlib.h>
#include <string>
#include <iostream>

using std::string;
using std::cerr;
using std::endl;

ParserCallbacks* g_callbacks = NULL; // &k_parserCallbacks;

void yylex_init(void **);
void yylex_destroy(void *);
void yyset_in(FILE *f, void *);
int yyparse(ParseState&);

ParseState::ParseState()
{
  yylex_init(&scanner_);
  filename_ = NULL;
  package_ = NULL;
}

ParseState::ParseState(string filename) : ParseState() {
  filename_ = strdup(filename.c_str());
}

ParseState::~ParseState()
{
  yylex_destroy(scanner_);
  free((void *)filename_);
  free((void *)package_);
}

const char *ParseState::FileName()
{
  return filename_;
}

char *ParseState::FileNameDup()
{
  const char *ret = FileName();

  if (ret)
    return strdup(ret);
  else
    return NULL;
}

const char *ParseState::Package()
{
  return g_currentPackage;
}

char *ParseState::PackageDup()
{
  const char *ret = Package();

  if (ret)
    return strdup(ret);
  else
    return NULL;
}

void ParseState::ProcessDocument(document_item_type* items)
{
  g_callbacks->document(items);
}

void ParseState::ProcessImport(buffer_type* statement)
{

  g_callbacks->import(statement);
}

void ParseState::ReportError(char *err)
{
  /* FIXME: We're printing out the line number as -1. We used to use yylineno
   * (which was NEVER correct even before reentrant parsing). Now we'll need
   * another way.
   */
  cerr << filename_ << ":" << -1 << ": " << string(err) << endl;
  error_ = 1;
}

bool ParseState::FoundNoErrors()
{
  return error_ == 0;
}

void *ParseState::Scanner()
{
  return scanner_;
}

bool ParseState::OpenFileFromDisk()
{
  FILE *in = fopen(FileName(), "r");

  if (! in)
    return false;

  yyset_in(in, Scanner());
  return true;
}

int ParseState::RunParser()
{
  int ret = yyparse(*this);

  free((void *)g_currentPackage);
  g_currentPackage = NULL;

  if (error_)
    return 1;

  return ret;
}
